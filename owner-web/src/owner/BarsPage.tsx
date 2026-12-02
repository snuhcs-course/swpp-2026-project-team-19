import { useState } from "react";
import { useLocation } from "react-router";
import { ApiError, errorMessage } from "../api/errors";
import { Button, ButtonLink } from "../ui/Button";
import { EmptyState } from "../ui/states";
import { QueryView } from "../ui/QueryView";
import { barBadge, isOpenApplication, seoulMonthDay } from "./applications";
import { AddBarButton, StatusBadge } from "./ApplicationsPage";
import { loadHiddenApplications } from "./hiddenApplications";
import { OwnerScreen } from "./OwnerScreen";
import { useHideClosedBar, useMe, useMyApplications, useMyBars, type ClosedBarCard } from "./queries";
import { useStartApplication } from "./startApplication";
import styles from "./owner.module.css";

/**
 * /owner/bars: the bars this owner manages, by name (spec 3.11.9), as the bar cards of the app's owner home
 * (android/.../ui/owner/OwnerRegistrationDashboard.kt). Choosing one opens /bars/:barId. Applications are on
 * /applications; this screen links there while one is open.
 *
 * Below them, the bars closed while the owner had them (spec 3.21.3): only the name and the closing date, with a
 * way to remove the card, as the app's closing design shows them. A notice handed over by the closing screen
 * (BarClosePage) is shown on top.
 */
export function BarsPage() {
  const userId = useMe().data?.userId;
  const bars = useMyBars();
  const applications = useMyApplications();
  const startApplication = useStartApplication(applications.data?.items);
  const [hidden] = useState(() => loadHiddenApplications(userId));
  // The bars do not wait for the applications: they only add a link, and fall back to it while unknown.
  const open = applications.data?.items.filter((application) => isOpenApplication(application, hidden)).length;
  const location = useLocation();
  // Kept for this visit only: read once, so it does not come back on a later render.
  const [notice] = useState(() => noticeOf(location.state));

  return (
    <OwnerScreen title="내 매장">
      {notice ? (
        <p className={styles.notice} role="status">
          {notice}
        </p>
      ) : null}
      <QueryView
        query={bars}
        loadingMessage="매장 목록을 불러오고 있어요."
        isEmpty={(data) => data.items.length === 0 && data.closedBars.length === 0}
        empty={
          <EmptyState
            title="아직 관리하는 매장이 없어요"
            description="운영팀이 신청을 승인하면 여기에서 매장을 관리할 수 있어요."
            action={
              applications.data?.items.length === 0 ? (
                <Button onClick={startApplication}>매장 등록 신청하기</Button>
              ) : (
                <ButtonLink to="/applications" variant="primary">
                  신청 현황 보기
                </ButtonLink>
              )
            }
          />
        }
      >
        {(data) => (
          <div className={styles.screen}>
            {data.items.length === 0 ? <p className={styles.cardText}>지금 관리하는 매장이 없어요.</p> : null}
            <ul className={styles.list} aria-label="내 매장 목록">
              {data.items.map((bar) => (
                <li key={bar.barId}>
                  <article className={styles.card} aria-label={bar.name}>
                    <div className={styles.cardHead}>
                      <h2 className={styles.cardTitle}>{bar.name}</h2>
                      <StatusBadge badge={barBadge(bar)} />
                    </div>
                    <p className={styles.cardText}>{bar.address}</p>
                    <div className={styles.actions}>
                      <ButtonLink to={`/bars/${bar.barId}`} variant="primary">
                        매장 관리하기
                      </ButtonLink>
                    </div>
                  </article>
                </li>
              ))}
            </ul>
            <ClosedBars cards={data.closedBars} />
            {open ? <ButtonLink to="/applications">{`신청 현황 ${open}건`}</ButtonLink> : null}
            <AddBarButton onClick={startApplication} />
          </div>
        )}
      </QueryView>
    </OwnerScreen>
  );
}

function noticeOf(state: unknown): string | null {
  const notice = (state as { notice?: unknown } | null)?.notice;
  return typeof notice === "string" ? notice : null;
}

export const CARD_GONE_NOTICE = "이미 정리된 매장이에요. 목록을 다시 불러왔어요.";

/** Bars closed while the owner had them (spec 3.21.3), latest first; "목록에서 삭제" hides a card for good. */
function ClosedBars({ cards }: { cards: readonly ClosedBarCard[] }) {
  const hide = useHideClosedBar();
  const [error, setError] = useState<string | null>(null);
  // The notice stays after the last card left, so a card already gone is said, not just dropped.
  if (cards.length === 0 && !error) return null;

  function remove(barId: string) {
    if (hide.isPending) return;
    setError(null);
    hide.mutate(barId, {
      onError: (failure) => {
        // Reopened or hidden elsewhere meanwhile: the list read again shows what is left.
        if (failure instanceof ApiError && failure.code === "CLOSED_BAR_NOT_FOUND") return setError(CARD_GONE_NOTICE);
        setError(errorMessage(failure));
      },
    });
  }

  return (
    <section aria-label="폐업한 매장">
      {cards.length === 0 ? null : (
        <ul className={styles.list} aria-label="폐업한 매장 목록">
          {cards.map((card) => (
            <li key={card.barId}>
              <article className={styles.card} aria-label={card.name}>
                <div className={styles.cardHead}>
                  <h2 className={styles.cardTitle}>{card.name}</h2>
                </div>
                <p className={styles.cardText}>{seoulMonthDay(card.closedAt) ?? ""} 폐업</p>
                <div className={styles.actions}>
                  <Button variant="secondary" busy={hide.isPending && hide.variables === card.barId} onClick={() => remove(card.barId)}>
                    목록에서 삭제
                  </Button>
                </div>
              </article>
            </li>
          ))}
        </ul>
      )}
      {error ? (
        <p className={styles.error} role="alert">
          {error}
        </p>
      ) : null}
    </section>
  );
}
