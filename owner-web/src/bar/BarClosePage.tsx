import { useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useNavigate } from "react-router";
import { ApiError, errorMessage } from "../api/errors";
import { OwnerScreen } from "../owner/OwnerScreen";
import { ownerQueryKeys, useBar, useCloseBar, type OwnedBar } from "../owner/queries";
import { BottomSheet } from "../ui/BottomSheet";
import { Button } from "../ui/Button";
import { BarQuery } from "./BarHomePage";
import styles from "./bar.module.css";

export const CLOSE_TITLE = "매장 폐업";
export const CLOSED_NOTICE = "폐업 처리했어요. 내 매장 목록에 폐업한 매장으로 남아요.";
export const LOST_NOTICE = "이 매장은 더 이상 관리하지 않아요. 내 매장 목록을 다시 불러왔어요.";

/**
 * /owner/bars/:barId/close: the owner closes the bar for good (spec 3.21.1). The app shows its closing screen with
 * mock data until the API it uses is out; this follows the spec. The ownership ends with it, so afterwards the bar
 * is only a card with its closing date on the bar list (3.21.3), where the owner is sent.
 */
export function BarClosePage({ bar }: { bar: OwnedBar }) {
  const detail = useBar(bar.barId);
  return (
    <OwnerScreen title={CLOSE_TITLE} backTo={`/bars/${bar.barId}`}>
      <BarQuery query={detail}>{(data) => <CloseForm barId={data.barId} name={data.name} />}</BarQuery>
    </OwnerScreen>
  );
}

function CloseForm({ barId, name }: { barId: string; name: string }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const close = useCloseBar(barId);
  const [agreed, setAgreed] = useState(false);
  const [asking, setAsking] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // To the bar list, then read it again: see useCloseBar.
  function leave(notice: string) {
    void navigate("/bars", { replace: true, state: { notice } });
    void queryClient.invalidateQueries({ queryKey: ownerQueryKeys.myBars, refetchType: "all" });
  }

  function confirm() {
    if (close.isPending) return;
    setError(null);
    close.mutate(undefined, {
      onSuccess: () => leave(CLOSED_NOTICE),
      onError: (failure) => {
        setAsking(false);
        const code = failure instanceof ApiError ? failure.code : null;
        // No longer the owner (3.21.1): also what a close whose answer was lost gets when sent again. The bar
        // list then shows the closed-bar card, or the bar gone if someone else ended the ownership.
        if (code === "FORBIDDEN") return leave(LOST_NOTICE);
        if (code === "BAR_NOT_FOUND") return leave(LOST_NOTICE);
        setError(errorMessage(failure));
      },
    });
  }

  return (
    <div className={styles.screen}>
      <section className={styles.section} aria-label="폐업 안내">
        <h2 className={styles.sectionTitle}>{name}을(를) 폐업 처리해요</h2>
        <ul className={styles.reviewLines}>
          <li>손님 검색, 지도, 매장 화면에서 더 이상 보이지 않아요.</li>
          <li>이 매장 관리가 끝나요. 검토 중인 정보 변경 요청과 진행 중인 메뉴 등록도 취소돼요.</li>
          <li>메뉴, 사진, 신청 기록은 지우지 않아요. 내 매장 목록에는 폐업일과 함께 남아요.</li>
          <li>사장님이 되돌릴 수 없어요. 다시 열려면 운영팀에 문의한 뒤 매장 등록을 다시 신청해야 해요.</li>
        </ul>
        <p className={styles.hint}>잠시 쉬는 거라면 폐업 대신 영업 상태에서 임시 휴업을 설정하세요.</p>
      </section>
      <label className={styles.check}>
        <input type="checkbox" checked={agreed} onChange={(event) => setAgreed(event.currentTarget.checked)} />
        위 내용을 확인했어요
      </label>
      {error ? (
        <p className={styles.error} role="alert">
          {error}
        </p>
      ) : null}
      <Button disabled={!agreed} busy={close.isPending} onClick={() => setAsking(true)}>
        폐업 처리하기
      </Button>

      <BottomSheet open={asking} title="정말 폐업할까요?" onClose={() => !close.isPending && setAsking(false)}>
        <p className={styles.sheetText}>폐업하면 이 매장을 더 이상 관리할 수 없어요.</p>
        <div className={styles.actions}>
          <Button variant="secondary" disabled={close.isPending} onClick={() => setAsking(false)}>
            닫기
          </Button>
          <Button busy={close.isPending} onClick={confirm}>
            폐업하기
          </Button>
        </div>
      </BottomSheet>
    </div>
  );
}
