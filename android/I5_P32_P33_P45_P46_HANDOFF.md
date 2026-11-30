# I5-P32/P33/P45/P46 Android handoff

Approved source: the interactive HTML reviewed in this chat on 2026-11-29, with the final P33 text below. The HTML's fixture names, counts and prices are not production data. Changes build on `main` at `c0c1416d`; backend, AI, owner-web and shared API specification files are outside this Android PR.

## Implemented Android behavior

- **P32**: the registration phone screen's Next button opens the existing Material bottom-sheet style with “전화번호를 공개할까요?”, “승인 후 매장 정보에서 바꿀 수 있어요.”, left “나중에”, right “동의”. The choice is part of the registration draft. Changing a linked or directly entered number invalidates consent; restoring an unanswered Review checkpoint returns to the phone step. The approved bar's actual `OwnerInfoHtmlV4Screen` has `전화번호` and a right-aligned `공개` checkbox. Saving, Back/discard and process-state restoration reuse the existing editor flow. Mock storage keeps a private number while customer preview omits it.
- **P33**: keep the existing title **새로운 위스키 안내** and replace its body with **BottleMap에 처음 등록되는 위스키가 있어요. 운영자가 확인한 후에 검색돼요.** For live publication, display it only after this import's acknowledged `result.unlinkedWhisky > 0`. An unknown/lost response does not manufacture a count or a new-whisky notice. Mock reviews retain their explicit fixture decision fallback.
- **P45**: P18 query/product lookups send the existing `includeSoldOut=true`, decode `soldOut`, and keep selling bars ahead of sold-out bars under all existing sorts. Each sold-out result has a badge; there is no extra sold-out section explanation. List/map selection remains usable. Customer menu mapping and owner customer-preview keep sold-out entries, order, price, options and discounts. Rows use the existing owner gray bottle/text and outlined badge, with no customer mutation actions.
- **P46**: the existing ViewModel launches bar-name and whisky requests as one structured operation. Either failure uses the existing whole-search error/retry. Product-ID follow-ups do not issue a bar-name request. Query candidates survive product/detail navigation, and new queries clear stale bar candidates. A unique exact whisky skips selection only when there are no bar candidates. A unique exact bar opens detail only when there are no whisky candidates, once per saved route to prevent a Back loop. Other results use the existing candidate rows, with separate sections when both kinds are present. Empty results use the approved combined-search copy.

## Backend integration (PR #235, merged as d982d606)

The agreed API is now implemented by the backend. Android consumes the existing contract; this PR does not change backend or shared specification files.

- P32: decode `phonePublic` on managed bars and application `proposedBar`; send it in `proposedBar` on a new-bar application, including false for “나중에”. Both choices can submit; an unanswered choice must return to consent. Only send PATCH `phonePublic` when changed. Keep the phone number, and never use `ownerContactPhonePublic` as its visibility flag. A retry cannot acknowledge an older pending application with a different number or privacy choice as the current submission.
- Backend guarantees: a hidden nonempty bar phone produces no customer phone and no owner-contact fallback. With no bar phone, existing contact consent rules apply. PATCH omission retains visibility. Old data defaults to true.
- P45: customer menu Retrofit calls now default to `includeSoldOut=true`, including guest and authenticated retry paths. The existing mapper/rendering retains returned sold-out rows, options, prices and order. All sold out remains a nonempty menu; a genuinely empty menu remains empty.
- P33: owner-web/shared wording alignment remains outside Android scope.
- Deployment and Galaxy S23 API verification remain distinct from source/CI checks. Merge alone does not prove the production rollout has completed.

## Verification and review scope

Run from the repository root:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin
```

New JVM coverage checks atomic two-request success/failure, retry, cancellation, query replacement, product follow-up, exact-bar routing, sold-out ordering and menu mapping, actual Retrofit `includeSoldOut` encoding/decoding without network access, consent invalidation and private-phone persistence, request encoding and unanswered-consent/retry guards. Compose test sources cover consent choices, the actual management editor checkbox, and retained read-only sold-out menus. Existing tests asserting sold-out exclusion were replaced by stronger status/price/persistence assertions because P45 changes that behavior; tests were not removed or skipped.

Galaxy S23 user report: 14 of the original 16 checklist items passed; items 10 and 11 were unverified. Items 3/5 confirmed only the temporary live guard, not completed phone visibility integration. Follow-up corrections equalize consent buttons to the secondary 48dp minimum and move sold-out badges inline with names. These corrections need device re-verification. Connected Compose execution is not claimed from source compilation. The browser-only QA checklist is [qa/i5-owner-search.html](qa/i5-owner-search.html), with individual outcomes and a single result-copy action. The file records no app credentials or actual phone numbers.

Risk areas for human review: privacy, FE/BE contract consumption, customer search navigation and owner permission/error behavior. No PR merge or auto-merge is authorized. The shared schedule was read; its status mutation was denied by automatic approval review and no time/date fields were changed.

## Galaxy S23 follow-up

The user requested equal consent button sizes and name-adjacent sold-out badges. Both are implemented without changing data contracts. See [the Korean backend coordination note](I5_P32_P45_BACKEND_COORDINATION.md) for a concrete explanation of the phone visibility flag and guest sold-out menu response gaps, and [the focused retest checklist](qa/i5-owner-search-retest.html). Historical clarification: that phrase referred to the former missing field; #235 has now supplied it.

Previous-head CI follow-up: Android CI passed, but Owner Compose UI CI failed two tests. The single newly added catalog item still produces one preview item (the prior count edit was incorrect), and the business-verification regression must explicitly accept the new phone consent sheet before submission. Both test flows were corrected without deleting/skipping tests or weakening their business assertions. New Compose assertions measure both consent buttons at 48dp and check sold-out badge/name alignment; local source compilation and remote execution are reported separately.

2026-11-30 integration follow-up: previous head c1a2be8b passed Android, Compose and AI CI. Phone visibility live guards were replaced with actual API integration after backend #235. Re-run the focused checklist against the deployed backend. Further PR merges are reserved for the user.

Read-only deployment check: https://bottlemap.o-r.kr/openapi.json exposes the new customer-menu includeSoldOut query, BarDetail.phonePublic and ProposedBarInput.phonePublic. This confirms schema availability, not a real private-phone write or device QA.

## Codex review follow-up (2026-11-30)

All three unresolved functional findings are Fix items. Existing-bar application notes now distinguish consent from decline while retaining the submitted number in the operator-only note. Retry validation compares that note, contactPhone and the explicitly returned contactPhonePublic before reusing a pending application; missing consent evidence also fails safely without clearing the newer draft. Unchanged retries still reuse the application after attachment failure. Existing-bar application approval does not change the existing bar's phonePublic (API 3.11.2); the Mock now preserves the stored candidate's setting for both applicant choices. New-bar approval still copies the application choice. No new API field or backend behavior is introduced.

The separate privacy / FE-BE human-review thread was already resolved by yhaeul. Focused device checks were added to qa/i5-owner-search-retest.html. Local verification results and new commit CI status are recorded in the PR; device checks remain pending until the user reports them.
