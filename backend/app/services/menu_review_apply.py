"""POST /api/menu-imports/{id}/review-and-apply: confirm the review and publish the menu in
one SERIALIZABLE transaction (API spec 8, flow doc 17).

Steps, all rolled back together on any error:

1. lock the bar row, then the import (spec 3.14.1: every request that changes a bar's menu
   takes the bar row first, so they run one after another); under the lock, an inactive bar is
   BAR_NOT_FOUND and the caller is checked again; an `applied` import returns its stored result
   (a retried request)
2. check the status and reviewVersion
3. rebuild the draft; if the board changed since it was made, store the new draft with a new
   reviewVersion and answer REVIEW_OUTDATED (the only write that is kept on an error)
4. validate the decisions (menu_review_validation)
5. create brands, products and aliases (menu_review_catalog)
6. record the decisions on extracted_items and extracted_options
7. publish the board (menu_publish): raise its version and stamp it with the time taken after
   the lock; record the applied changes in menu_import_changes
8. mark the import applied at the same time

A serialization failure reruns everything from step 1, up to three attempts in total
(app.services.serializable).
"""

from dataclasses import replace
from uuid import UUID

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.errors import ApiError
from app.core.security import Principal
from app.models import (
    Bar,
    BarMenuItem,
    BarStatus,
    Brand,
    CheckReason,
    ExtractedItem,
    ExtractionRun,
    ImportStatus,
    MatchMethod,
    MenuBoard,
    MenuChangeDecision,
    MenuChangeType,
    MenuImage,
    MenuImport,
    MenuImportChange,
    MenuItemKind,
    Product,
    ReviewStatus,
)
from app.schemas.menu_review import (
    ConfirmNonProduct,
    PublishWithoutProduct,
    Reject,
    ReviewAndApplyRequest,
    ReviewAppliedResponse,
    ReviewResult,
    SelectExistingProduct,
)
from app.services.bar_access import can_manage_bar, forbidden, is_operator
from app.services.bar_menu import bar_not_found
from app.services.menu_checks import dismiss_open_checks, move_open_check, raise_check, settle_linked
from app.services.menu_draft import build_draft, draft_compared_items, replace_draft
from app.matching.db_catalog import DbCatalog
from app.matching.pick_check import check_pick, db_similarities
from app.matching.rematch import name_corrected
from app.services.menu_publish import (
    AppliedChange,
    BoardEntry,
    PublishPlan,
    published_type,
    review_plan,
    write_board,
)
from app.services.menu_review_catalog import CatalogResult, create_catalog_entries
from app.services.menu_review_draft import clear_review_draft
from app.services.menu_review_validation import ReviewedItem, ValidatedReview, pending_changes, validate_review
from app.services.menu_type import extracted
from app.services.serializable import SessionFactory, run_serializable, write_conflict
from app.services.users import caller_user_id


def _review_url(menu_import_id: UUID) -> str:
    return f"/api/menu-imports/{menu_import_id}"


def _outdated(menu_import: MenuImport, submitted: int) -> ApiError:
    return ApiError(
        409,
        "REVIEW_OUTDATED",
        "검수 데이터가 변경되었습니다. 최신 내용을 다시 확인해 주세요.",
        details={
            "menuImportId": str(menu_import.id),
            "submittedReviewVersion": submitted,
            "currentReviewVersion": menu_import.review_version,
            "reviewUrl": _review_url(menu_import.id),
        },
    )


def _change_key(change_type: MenuChangeType, extracted_item_id: UUID | None, bar_menu_item_id: UUID | None):
    """add/update belong to a menu line, remove to a board entry."""
    if change_type == MenuChangeType.REMOVE:
        return ("board", bar_menu_item_id)
    return ("line", extracted_item_id)


# ---- recording ----


def _corrected(final_value, extracted_value):
    """A correction column holds a different value the reviewer sent. A cleared value (null) is not
    recorded: null there means "not corrected" (spec 8.1)."""
    return final_value if final_value is not None and final_value != extracted_value else None


def _record_options(entry: ReviewedItem) -> bool:
    """Store the corrections of the extracted options the line kept; True when the reviewer changed the
    options at all (a value, a removed option or an added one)."""
    kept_ids = set()
    changed = False
    for final in entry.options:
        option = final.option
        if option is None:
            changed = True
            continue
        kept_ids.add(option.id)
        option.corrected_option_label = _corrected(final.label, option.extracted_option_label)
        option.corrected_pour_ml = _corrected(final.pour_ml, option.extracted_pour_ml)
        option.corrected_price_krw = _corrected(final.price_krw, option.extracted_price_krw)
        changed |= (final.label, final.pour_ml, final.price_krw) != (
            option.extracted_option_label,
            option.extracted_pour_ml,
            option.extracted_price_krw,
        )
    return changed or kept_ids != {option.id for option in entry.item.options}


def _record_item(entry: ReviewedItem, catalog: CatalogResult, review: ValidatedReview) -> None:
    item, decision = entry.item, entry.decision
    final_type = decision.finalLineType
    item.corrected_line_type = None if final_type == item.extracted_line_type else final_type
    item.reviewed_at = func.now()
    if isinstance(decision, (ConfirmNonProduct, Reject)):
        item.selected_product_id = item.selected_match_method = item.match_confidence = None
        item.corrected_product_name = item.corrected_kind = None
        if isinstance(decision, Reject):
            item.review_status = ReviewStatus.REJECTED
        else:
            item.review_status = ReviewStatus.CONFIRMED if item.corrected_line_type is None else ReviewStatus.CORRECTED
        return

    name = decision.correctedProductName
    item.corrected_product_name = name if name is not None and name != item.extracted_product_name else None
    # A line published with a product is a whisky (spec 8.10); the AI's kind defaults to whisky.
    final_kind = MenuItemKind(decision.kind) if isinstance(decision, PublishWithoutProduct) else MenuItemKind.WHISKY
    item.corrected_kind = final_kind if final_kind != (item.extracted_kind or MenuItemKind.WHISKY) else None
    options_corrected = _record_options(entry)
    product_id = review.final_product(entry, catalog.product_ids.get(item.id))
    if review.relinked(entry):
        # The reviewer corrected the name and rematching decided the link (spec 8.11): a person's change,
        # so the link is manual with no score; a link it undid is stored like a line without a product.
        item.selected_product_id = product_id
        item.selected_match_method = MatchMethod.MANUAL if product_id is not None else None
        item.match_confidence = None
        item.review_status = ReviewStatus.CORRECTED
        return
    if isinstance(decision, PublishWithoutProduct):
        item.selected_product_id = item.selected_match_method = item.match_confidence = None
        # Publishing an unmatched line as it was read accepts the system's result (no product found).
        unchanged = (
            not item.candidates
            and item.corrected_line_type is None
            and item.corrected_product_name is None
            and item.corrected_kind is None
            # A reviewer who sends another category, subtype or glass than the AI read corrected the line.
            and (final_kind != MenuItemKind.OTHER or published_type(entry) == extracted(item))
        )
        item.review_status = ReviewStatus.CONFIRMED if unchanged and not options_corrected else ReviewStatus.CORRECTED
        return

    candidates = {c.product_id: c for c in item.candidates}
    top = item.candidates[0] if item.candidates else None
    kept_top = isinstance(decision, SelectExistingProduct) and top is not None and top.product_id == product_id
    item.selected_product_id = product_id
    # The rank-1 method only when the proposal was kept; any other choice is manual, but a
    # chosen candidate keeps the score the system gave it.
    item.selected_match_method = top.method if kept_top else MatchMethod.MANUAL
    item.match_confidence = candidates[product_id].score if product_id in candidates else None
    unchanged = (
        kept_top
        and item.corrected_line_type is None
        and item.corrected_product_name is None
        and item.corrected_kind is None
    )
    item.review_status = ReviewStatus.CONFIRMED if unchanged and not options_corrected else ReviewStatus.CORRECTED


def _record_changes(
    session: Session, menu_import: MenuImport, review: ValidatedReview, applied: list[AppliedChange]
) -> None:
    """Leave the changes actually applied (apply) and the ones the reviewer ignored (ignore).

    A draft row keeps its id and takes the final type when the reviewer's decisions changed it
    (e.g. an add became an update). An applied draft row that ended up changing nothing is
    deleted, and a change the draft did not have is inserted. A draft row of merged lines is the
    final change of any of its lines (spec 8.12), since the first line may not be published.
    """
    applied_by_key = {}
    for change in applied:
        lines = change.extracted_item_ids or (change.extracted_item_id,)
        keys = [_change_key(change.change_type, line, change.bar_menu_item_id) for line in lines]
        applied_by_key.update(dict.fromkeys(keys, change))
    taken: set[int] = set()
    for row in review.changes:
        row.decision = review.change_decisions[row.id]
        row.reviewed_at = func.now()
        if row.decision == MenuChangeDecision.IGNORE:
            continue
        lines = review.change_lines.get(row.id) or (row.extracted_item_id,)
        final = next(
            (
                change
                for line in lines
                if (change := applied_by_key.get(_change_key(row.change_type, line, row.bar_menu_item_id)))
                and id(change) not in taken
            ),
            None,
        )
        if final is None:
            session.delete(row)
            continue
        taken.add(id(final))
        row.change_type = final.change_type
        row.extracted_item_id = final.extracted_item_id
        row.bar_menu_item_id = final.bar_menu_item_id
    for change in applied:
        if id(change) in taken:
            continue
        session.add(
            MenuImportChange(
                menu_import_id=menu_import.id,
                change_type=change.change_type,
                extracted_item_id=change.extracted_item_id,
                bar_menu_item_id=change.bar_menu_item_id,
                decision=MenuChangeDecision.APPLY,
                reviewed_at=func.now(),
            )
        )


def applied_response(session: Session, menu_import: MenuImport) -> ReviewAppliedResponse:
    """The result of an applied import, computed from what was stored, so a repeated request
    gets the same answer as the first one."""
    decisions = session.execute(
        select(MenuImportChange.change_type, MenuImportChange.decision).where(
            MenuImportChange.menu_import_id == menu_import.id
        )
    ).all()
    applied = [change_type for change_type, decision in decisions if decision == MenuChangeDecision.APPLY]
    import_items = (
        select(ExtractedItem.id)
        .join(ExtractionRun, ExtractionRun.id == ExtractedItem.extraction_run_id)
        .join(MenuImage, MenuImage.id == ExtractionRun.menu_image_id)
        .where(MenuImage.menu_import_id == menu_import.id)
    )
    created = session.execute(
        select(Product.created_at, Brand.id, Brand.created_at)
        .join(Brand, Brand.id == Product.brand_id)
        .where(Product.created_from_extracted_item_id.in_(import_items))
    ).all()
    # now() is fixed within a transaction, so a brand created by this review has the same
    # created_at as the products created with it.
    created_brands = {brand_id for product_at, brand_id, brand_at in created if brand_at == product_at}
    board_id = session.scalar(select(MenuBoard.id).where(MenuBoard.last_import_id == menu_import.id))
    # Items this import added or changed that are whiskies without a product (spec 8.8).
    unlinked_whisky = session.scalar(
        select(func.count(func.distinct(BarMenuItem.id)))
        .join(MenuImportChange, MenuImportChange.bar_menu_item_id == BarMenuItem.id)
        .where(
            MenuImportChange.menu_import_id == menu_import.id,
            MenuImportChange.decision == MenuChangeDecision.APPLY,
            MenuImportChange.change_type.in_([MenuChangeType.ADD, MenuChangeType.UPDATE]),
            BarMenuItem.product_id.is_(None),
            BarMenuItem.kind == MenuItemKind.WHISKY,
        )
    )
    return ReviewAppliedResponse(
        menuImportId=menu_import.id,
        status="applied",
        reviewVersion=menu_import.review_version,
        appliedAt=menu_import.review_confirmed_at,
        menuBoardId=board_id,
        result=ReviewResult(
            added=applied.count(MenuChangeType.ADD),
            updated=applied.count(MenuChangeType.UPDATE),
            removed=applied.count(MenuChangeType.REMOVE),
            ignored=sum(1 for _, decision in decisions if decision == MenuChangeDecision.IGNORE),
            createdBrands=len(created_brands),
            createdProducts=len(created),
            unlinkedWhisky=unlinked_whisky,
        ),
    )


def _settle_checks(
    session: Session,
    menu_import: MenuImport,
    review: ValidatedReview,
    plan: PublishPlan,
    items: list[BarMenuItem],
    old_item_ids: set[UUID],
) -> None:
    """Keep the operator checks right after the board was written (spec 3.18.1, 8.11):

    - an item a rematched line took the place of passes its open check to the line's item;
    - an unlinked item a line linked to a product loses its unlinked reasons;
    - a line whose link rematching changed raises relinked_by_name, or unlinked_by_name when it was left
      without a product; a whisky published without a product raises unlinked, each line a source;
    - an item that became other, or left the board, has no open check.
    """
    catalog = DbCatalog(session)
    similarities = _LazySimilarities(session)
    reviewed_by_id = review.by_id
    displaced_into: dict[UUID, list[UUID]] = {}
    for displaced, first_line in plan.replaced.items():
        displaced_into.setdefault(first_line, []).append(displaced)
    for entry, item in zip(plan.entries, items):
        for displaced in displaced_into.get(entry.extracted_item_id, ()):
            if displaced != item.id and displaced not in plan.linked_items:
                move_open_check(session, displaced, item, entry.display_name)
        if entry.bar_menu_item_id in plan.linked_items:
            settle_linked(session, entry.bar_menu_item_id, item, entry.display_name)
        if item.product_id is None and item.kind == MenuItemKind.OTHER:
            dismiss_open_checks(session, {item.id})
            continue
        for line in plan.entry_lines.get(entry.extracted_item_id, ()):
            reviewed = reviewed_by_id[line]
            if review.relinked(reviewed):
                reason = CheckReason.RELINKED_BY_NAME if item.product_id else CheckReason.UNLINKED_BY_NAME
            elif item.product_id is None and reviewed.is_unlinked:
                reason = CheckReason.UNLINKED
            else:
                continue
            raise_check(
                session,
                item,
                entry.display_name,
                reason,
                source_menu_import_id=menu_import.id,
                source_extracted_item_id=line,
            )
        if entry.extracted_item_id in plan.discarded:
            _raise_price_conflict(session, menu_import, item, entry.display_name, plan.discarded[entry.extracted_item_id])
        _raise_attribute_conflicts(session, menu_import, reviewed_by_id, plan, entry, item, catalog, similarities)
    dismiss_open_checks(
        session, old_item_ids - {item.id for item in items} - plan.linked_items - set(plan.replaced)
    )


def _raise_attribute_conflicts(
    session: Session,
    menu_import: MenuImport,
    reviewed_by_id: dict[UUID, ReviewedItem],
    plan: PublishPlan,
    entry: BoardEntry,
    item: BarMenuItem,
    catalog: DbCatalog,
    similarities: "_LazySimilarities",
) -> None:
    """A chosen product that does not fit the line (spec 8.7, app.matching.pick_check): its age differs
    from the line's, or another product of its brand is closer to the line's name. Published as chosen,
    and shown to an operator with the line as source. Only lines published with an existing product the
    reviewer chose without correcting the name; a corrected name is matched again (8.11), and a new
    product or a line without one is not compared. Whoever submitted it."""
    if item.product_id is None or entry.extracted_item_id is None:
        return
    for line in plan.entry_lines.get(entry.extracted_item_id, ()):
        reviewed = reviewed_by_id[line]
        decision = reviewed.decision
        if not isinstance(decision, SelectExistingProduct):
            continue
        if name_corrected(decision.correctedProductName, reviewed.item.extracted_product_name):
            continue
        source = reviewed.item
        name = source.extracted_product_name or source.raw_text
        if not check_pick(name, source.extracted_age_years, item.product_id, catalog, similarities).fits:
            raise_check(
                session,
                item,
                entry.display_name,
                CheckReason.ATTRIBUTE_CONFLICT,
                source_menu_import_id=menu_import.id,
                source_extracted_item_id=line,
            )


class _LazySimilarities:
    """The catalog similarities for one submission (pick_check.db_similarities): looked up when the
    first line needs the comparison and reused for every other entry, so the catalog version is read
    at most once while the bar is locked, and not at all when no line is compared."""

    def __init__(self, session: Session) -> None:
        self._session = session
        self._similarities = None

    def __call__(self, query: str):
        if self._similarities is None:
            self._similarities = db_similarities(self._session)
        return self._similarities(query)


def _raise_price_conflict(
    session: Session, menu_import: MenuImport, item: BarMenuItem, display_name: str, discarded: list[dict]
) -> None:
    """Merged lines whose prices met (spec 8.12): the earlier price was kept, and the dropped options wait
    for an operator, each line that lost one as a source of `price_conflict`."""
    check = None
    for line in dict.fromkeys(option["extractedItemId"] for option in discarded):
        check = raise_check(
            session,
            item,
            display_name,
            CheckReason.PRICE_CONFLICT,
            source_menu_import_id=menu_import.id,
            source_extracted_item_id=UUID(line),
        )
    check.discarded_options = [*check.discarded_options, *discarded]


# ---- the transaction ----


def _draft_keys(changes) -> set[tuple]:
    return {(c.change_type, c.extracted_item_id, c.bar_menu_item_id) for c in changes}


def _apply_once(
    session: Session, import_id: UUID, request: ReviewAndApplyRequest, principal: Principal
) -> ReviewAppliedResponse:
    # The route has checked that the import exists. Lock its bar before the import, the order every
    # menu request uses, so this cannot deadlock with a manual edit or an upload.
    bar_id = session.scalar(select(MenuImport.bar_id).where(MenuImport.id == import_id))
    status = session.scalar(select(Bar.status).where(Bar.id == bar_id).with_for_update())
    # Checked under the lock (spec 3.14.1): an inactive bar takes no menu change, and an owner revoked
    # after the route's check is refused here.
    if status != BarStatus.ACTIVE:
        raise bar_not_found(str(bar_id))
    if not can_manage_bar(session, principal, bar_id):
        raise forbidden()
    # clock_timestamp(), not now(): a publish that waited for the lock must not look older than a
    # request that committed while it waited (spec 3.14.1).
    published_at = session.scalar(select(func.clock_timestamp()))
    menu_import = session.scalar(select(MenuImport).where(MenuImport.id == import_id).with_for_update())
    if menu_import.status == ImportStatus.APPLIED:
        return applied_response(session, menu_import)
    if menu_import.status != ImportStatus.READY_FOR_REVIEW:
        raise ApiError(
            409,
            "INVALID_IMPORT_STATE",
            "지금 상태에서는 검수 결과를 제출할 수 없습니다.",
            details={"menuImportId": str(menu_import.id), "status": menu_import.status.value},
        )
    if request.reviewVersion != menu_import.review_version:
        raise _outdated(menu_import, request.reviewVersion)

    # The board may have changed since the draft was made; the reviewer then saw a stale diff.
    if _draft_keys(build_draft(session, menu_import)) != _draft_keys(pending_changes(session, menu_import)):
        replace_draft(session, menu_import)
        session.commit()
        raise _outdated(menu_import, request.reviewVersion)

    review = validate_review(session, menu_import, request, operator=is_operator(session, principal))
    catalog = create_catalog_entries(
        session, menu_import, review, created_by_user_id=caller_user_id(session, principal)
    )
    for entry in review.items:
        _record_item(entry, catalog, review)
    compared = draft_compared_items(session, menu_import)
    board, plan = review_plan(session, menu_import.bar_id, menu_import.mode, review, catalog, compared)
    old_item_ids = {entry.bar_menu_item_id for entry in board.entries} if board is not None else set()
    _, items = write_board(session, board, menu_import.bar_id, menu_import.id, plan.entries, published_at=published_at)
    _settle_checks(session, menu_import, review, plan, items, old_item_ids)
    # Record the bar menu item each added or updated line was published as: an added line's item exists
    # only now, and a takeover may have moved the line to the item of a product the bar sold before. The
    # result counts unlinked items from these rows (spec 8.8).
    item_of_line = {e.extracted_item_id: item.id for e, item in zip(plan.entries, items) if e.extracted_item_id}
    changes = [
        replace(c, bar_menu_item_id=item_of_line[c.extracted_item_id])
        if c.change_type in (MenuChangeType.ADD, MenuChangeType.UPDATE)
        else c
        for c in plan.changes
    ]
    _record_changes(session, menu_import, review, changes)
    menu_import.status = ImportStatus.APPLIED
    # The draft has done its job; its version stays (spec 5.9).
    clear_review_draft(menu_import)
    menu_import.review_confirmed_at = published_at
    menu_import.completed_at = published_at
    session.flush()
    session.refresh(menu_import)
    return applied_response(session, menu_import)


def review_and_apply(
    session_factory: SessionFactory, import_id: UUID, request: ReviewAndApplyRequest, principal: Principal
) -> ReviewAppliedResponse:
    return run_serializable(
        session_factory,
        lambda session: _apply_once(session, import_id, request, principal),
        label=f"review-and-apply {import_id}",
        conflict=write_conflict(
            "다른 요청과 동시에 처리되어 반영하지 못했습니다. 잠시 후 다시 제출해 주세요.",
            details={"menuImportId": str(import_id)},
        ),
    )
