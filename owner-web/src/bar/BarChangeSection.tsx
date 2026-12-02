import { useState } from "react";
import { ApiError, errorMessage } from "../api/errors";
import { SummaryRow } from "../application/parts";
import { seoulMonthDay } from "../owner/applications";
import { useBarChangeRequests, useCancelBarChange, useDismissBarChange, type BarDetail } from "../owner/queries";
import { BottomSheet } from "../ui/BottomSheet";
import { Button, ButtonLink } from "../ui/Button";
import { inReview, lastRejected, requestedLines } from "./barChange";
import { customerPhoneHint } from "./barInfo";
import styles from "./bar.module.css";

export const CHANGE_CANCELED_NOTICE = "변경 요청을 취소했어요.";
export const CHANGE_HANDLED_NOTICE = "운영자가 이미 처리한 요청이에요. 지금 상태를 다시 불러왔어요.";
export const CHANGE_LINK = "기본 정보 변경 요청";

/**
 * The bar's name, address and phone on the info screen, with the owner's change request (spec 3.20): "검토 중"
 * and a way to cancel while one is pending, why the last one was rejected with a way to close that notice (hiding
 * the request, 3.20.9), or a way to ask for a change. The requests load on their own, so the form around this
 * works while they load or fail.
 */
export function BarChangeSection({
  bar,
}: {
  bar: Pick<BarDetail, "barId" | "name" | "address" | "phone" | "customerPhone" | "customerPhoneSource">;
}) {
  const requests = useBarChangeRequests(bar.barId);
  const [notice, setNotice] = useState<string | null>(null);
  const [cancelId, setCancelId] = useState<string | null>(null);

  return (
    <section className={styles.section} aria-label="기본 정보">
      <SummaryRow label="매장명" value={bar.name} />
      <SummaryRow label="주소" value={bar.address} />
      <SummaryRow label="전화번호" value={bar.phone ?? "없음"} />
      <p className={styles.hint}>{customerPhoneHint(bar)}</p>
      {notice ? (
        <p className={styles.hint} role="status">
          {notice}
        </p>
      ) : null}
      <ChangeStatus
        barId={bar.barId}
        requests={requests}
        onCancel={(changeRequestId) => {
          setNotice(null);
          setCancelId(changeRequestId);
        }}
        onNotice={setNotice}
      />
      <CancelChangeSheet barId={bar.barId} changeRequestId={cancelId} onClose={() => setCancelId(null)} onNotice={setNotice} />
    </section>
  );
}

function ChangeStatus({
  barId,
  requests,
  onCancel,
  onNotice,
}: {
  barId: string;
  requests: ReturnType<typeof useBarChangeRequests>;
  onCancel: (changeRequestId: string) => void;
  onNotice: (message: string | null) => void;
}) {
  const dismiss = useDismissBarChange(barId);
  const [dismissError, setDismissError] = useState<string | null>(null);

  function close(changeRequestId: string) {
    if (dismiss.isPending) return;
    setDismissError(null);
    onNotice(null);
    dismiss.mutate(changeRequestId, {
      onError: (failure) => {
        const code = failure instanceof ApiError ? failure.code : null;
        // Gone or no longer closable: the requests read again show what is there now.
        if (code === "BAR_CHANGE_REQUEST_NOT_FOUND" || code === "INVALID_CHANGE_REQUEST_STATE") return onNotice(CHANGE_HANDLED_NOTICE);
        setDismissError(errorMessage(failure));
      },
    });
  }

  if (requests.isPending) {
    return (
      <p className={styles.hint} role="status">
        변경 요청 상태를 불러오고 있어요.
      </p>
    );
  }
  if (requests.isError && requests.data === undefined) {
    const forbidden = requests.error instanceof ApiError && requests.error.status === 403;
    return (
      <div role="alert">
        <p className={styles.error}>변경 요청 상태를 불러오지 못했어요. {errorMessage(requests.error)}</p>
        {forbidden ? null : (
          <Button variant="text" busy={requests.isFetching} onClick={() => void requests.refetch()}>
            다시 시도
          </Button>
        )}
      </div>
    );
  }
  const items = requests.data?.items ?? [];
  const pending = inReview(items);
  if (pending) {
    return (
      <div className={styles.review} role="group" aria-label="검토 중인 변경 요청">
        <p className={styles.reviewTitle}>
          <span className={styles.reviewBadge}>검토 중</span> 운영자가 확인하면 반영돼요.
        </p>
        <ul className={styles.reviewLines}>
          {requestedLines(pending).map((line) => (
            <li key={line}>{line}</li>
          ))}
        </ul>
        <p className={styles.hint}>{seoulMonthDay(pending.createdAt) ?? ""} 요청</p>
        <Button variant="secondary" onClick={() => onCancel(pending.changeRequestId)}>
          변경 요청 취소
        </Button>
      </div>
    );
  }
  const rejected = lastRejected(items);
  return (
    <>
      {rejected ? (
        <div className={styles.review} role="group" aria-label="반려된 변경 요청">
          <p className={styles.error}>지난 변경 요청이 반려됐어요. 사유: {rejected.rejectionReason}</p>
          <ul className={styles.reviewLines}>
            {requestedLines(rejected).map((line) => (
              <li key={line}>{line}</li>
            ))}
          </ul>
          <Button variant="text" busy={dismiss.isPending} onClick={() => close(rejected.changeRequestId)}>
            확인했어요
          </Button>
          {dismissError ? (
            <p className={styles.error} role="alert">
              {dismissError}
            </p>
          ) : null}
        </div>
      ) : null}
      <p className={styles.hint}>매장명, 주소, 전화번호는 운영자가 확인한 뒤에 바뀌어요.</p>
      <ButtonLink to={`/bars/${barId}/info/change`}>{CHANGE_LINK}</ButtonLink>
    </>
  );
}

/** "변경 요청을 취소할까요?", then POST .../cancel with the handling of spec 3.20.4. */
function CancelChangeSheet({
  barId,
  changeRequestId,
  onClose,
  onNotice,
}: {
  barId: string;
  changeRequestId: string | null;
  onClose: () => void;
  onNotice: (message: string) => void;
}) {
  const cancel = useCancelBarChange(barId);
  const [error, setError] = useState<string | null>(null);
  const busy = cancel.isPending;

  function close() {
    if (busy) return;
    setError(null);
    onClose();
  }

  function confirm() {
    if (!changeRequestId || busy) return;
    setError(null);
    cancel.mutate(changeRequestId, {
      onSuccess: () => {
        onClose();
        onNotice(CHANGE_CANCELED_NOTICE);
      },
      onError: (failure) => {
        const code = failure instanceof ApiError ? failure.code : null;
        // Approved, rejected or gone meanwhile: the requests read again show what happened.
        if (code === "INVALID_CHANGE_REQUEST_STATE" || code === "BAR_CHANGE_REQUEST_NOT_FOUND") {
          onClose();
          onNotice(CHANGE_HANDLED_NOTICE);
          return;
        }
        setError(errorMessage(failure));
      },
    });
  }

  return (
    <BottomSheet open={changeRequestId !== null} title="변경 요청을 취소할까요?" onClose={close}>
      <p className={styles.sheetText}>매장명과 주소는 지금 그대로 남아요. 다시 요청할 수 있어요.</p>
      {error ? (
        <p className={styles.error} role="alert">
          {error}
        </p>
      ) : null}
      <div className={styles.actions}>
        <Button variant="secondary" disabled={busy} onClick={close}>
          닫기
        </Button>
        <Button busy={busy} onClick={confirm}>
          취소하기
        </Button>
      </div>
    </BottomSheet>
  );
}
