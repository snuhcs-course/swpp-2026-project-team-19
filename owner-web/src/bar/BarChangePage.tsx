import { useQueryClient } from "@tanstack/react-query";
import { useRef, useState } from "react";
import { useNavigate } from "react-router";
import { ApiError, errorMessage, fieldErrorMessages } from "../api/errors";
import { SummaryRow } from "../application/parts";
import { searchAddress, type AddressResult } from "../application/kakaoAddress";
import { readConfig } from "../config";
import { OwnerScreen } from "../owner/OwnerScreen";
import { ownerQueryKeys, useBar, useBarChangeRequests, useRequestBarChange, type BarDetail, type OwnedBar } from "../owner/queries";
import { BottomSheet } from "../ui/BottomSheet";
import { Button, ButtonLink } from "../ui/Button";
import { TextField } from "../ui/TextField";
import { BarQuery } from "./BarHomePage";
import {
  MAX_NAME,
  barChangeBody,
  barChangeErrors,
  changeFieldOfPath,
  changeFormFromBar,
  fullAddress,
  hasChangeEdits,
  inReview,
  requestedLines,
  type BarChangeField,
  type BarChangeForm,
} from "./barChange";
import { characterCount } from "./barInfo";
import { useLeaveGuard } from "./useLeaveGuard";
import styles from "./bar.module.css";

const NO_CHANGES = "지금 매장 정보와 같아요. 바꿀 매장명, 주소나 전화번호를 입력해 주세요.";
export const CHANGE_TITLE = "기본 정보 변경 요청";

/**
 * /owner/bars/:barId/info/change: asks an operator to change the bar's name, address or phone (spec 3.20.2). The
 * address is picked from the Kakao search, which gives its coordinates; a floor or unit goes after it. While
 * a request is in review this screen only shows it: one pending request per bar.
 */
export function BarChangePage({ bar }: { bar: OwnedBar }) {
  const detail = useBar(bar.barId);
  const requests = useBarChangeRequests(bar.barId);
  return (
    <OwnerScreen title={CHANGE_TITLE} backTo={`/bars/${bar.barId}/info`}>
      <BarQuery query={detail} keepDataOnRefetchError>
        {(data) => (
          <BarQuery query={requests} keepDataOnRefetchError>
            {({ items }) => {
              const pending = inReview(items);
              return pending ? <InReview barId={data.barId} lines={requestedLines(pending)} /> : <ChangeForm bar={data} />;
            }}
          </BarQuery>
        )}
      </BarQuery>
    </OwnerScreen>
  );
}

function InReview({ barId, lines }: { barId: string; lines: string[] }) {
  return (
    <div className={styles.screen}>
      <div className={styles.review} role="group" aria-label="검토 중인 변경 요청">
        <p className={styles.reviewTitle}>
          <span className={styles.reviewBadge}>검토 중</span> 이미 보낸 변경 요청이 있어요.
        </p>
        <ul className={styles.reviewLines}>
          {lines.map((line) => (
            <li key={line}>{line}</li>
          ))}
        </ul>
      </div>
      <p className={styles.hint}>다른 내용으로 바꾸려면 매장 정보 관리에서 요청을 취소한 뒤 다시 보내 주세요.</p>
      <ButtonLink to={`/bars/${barId}/info`}>매장 정보 관리로</ButtonLink>
    </div>
  );
}

function ChangeForm({ bar }: { bar: BarDetail }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const request = useRequestBarChange(bar.barId);
  // Compared with the bar as opened, as the info form does: a refetch does not move what counts as a change.
  const [opened] = useState(bar);
  const [form, setForm] = useState<BarChangeForm>(() => changeFormFromBar(opened));
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<AddressResult[] | null>(null);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  // Bumped by each search and each edit of the query: an answer for an older one is dropped, so a result
  // listed under the field is always for the text in it.
  const searchId = useRef(0);
  const [serverErrors, setServerErrors] = useState<Partial<Record<BarChangeField, string>>>({});
  const [error, setError] = useState<string | null>(null);
  const guard = useLeaveGuard(hasChangeEdits(opened, form), request.isPending);

  const inputErrors = barChangeErrors(form, changeFormFromBar(opened));
  const fieldError = (field: BarChangeField) => inputErrors[field] ?? serverErrors[field];
  const body = barChangeBody(opened, form);
  const ready = Object.keys(inputErrors).length === 0 && Object.keys(body).length > 0;

  function change(next: Partial<BarChangeForm>, field: BarChangeField) {
    setForm((current) => ({ ...current, ...next }));
    setError(null);
    setServerErrors(({ [field]: _, ...rest }) => rest);
  }

  function editQuery(text: string) {
    searchId.current++;
    setQuery(text);
    setResults(null);
    setSearchError(null);
    setSearching(false);
  }

  async function search() {
    const id = ++searchId.current;
    setSearching(true);
    setSearchError(null);
    try {
      const found = await searchAddress(readConfig().kakaoJavascriptKey, query.trim());
      if (id !== searchId.current) return;
      setResults(found);
      if (found.length === 0) setSearchError("주소를 찾지 못했어요. 도로명 주소나 건물명으로 다시 찾아 주세요.");
    } catch (failure) {
      if (id !== searchId.current) return;
      setResults(null);
      // Unlike a new bar's application, the address cannot be typed: the map position comes from the search.
      setSearchError(
        failure instanceof Error && failure.message.startsWith("주소 검색을 쓸 수 없어요")
          ? "지금은 주소 검색을 쓸 수 없어서 주소를 바꿀 수 없어요. 매장명은 바꿀 수 있어요."
          : failure instanceof Error
            ? failure.message
            : "주소를 찾지 못했어요. 잠시 후 다시 시도해 주세요.",
      );
    } finally {
      if (id === searchId.current) setSearching(false);
    }
  }

  function send() {
    if (request.isPending) return;
    if (!ready) return setError(Object.keys(inputErrors).length ? "입력한 내용을 확인해 주세요." : NO_CHANGES);
    setError(null);
    setServerErrors({});
    request.mutate(body, {
      onSuccess: () => {
        guard.release();
        void navigate(`/bars/${bar.barId}/info`);
      },
      onError: handleFailure,
    });
  }

  function handleFailure(failure: unknown) {
    if (!(failure instanceof ApiError)) return setError(errorMessage(failure));
    switch (failure.code) {
      case "VALIDATION_FAILED": {
        if (failure.fieldErrors.some((item) => item.code === "NO_CHANGES")) return setError(NO_CHANGES);
        const messages = fieldErrorMessages(failure);
        const byField: Partial<Record<BarChangeField, string>> = {};
        for (const item of failure.fieldErrors) {
          const field = changeFieldOfPath(item.path);
          if (field && !byField[field]) byField[field] = messages[item.path];
        }
        setServerErrors(byField);
        return setError(Object.keys(byField).length ? "입력한 내용을 확인해 주세요." : errorMessage(failure));
      }
      case "BAR_CHANGE_REQUEST_EXISTS":
        // Sent from elsewhere meanwhile, or a first try whose answer was lost: the requests read again
        // (useRequestBarChange) put this screen in review.
        guard.release();
        return setError("이미 검토 중인 변경 요청이 있어요.");
      case "FORBIDDEN":
        // No longer this bar's owner (spec 3.11.10): the bar list decides what the owner may still open.
        setError("이 매장을 관리할 권한이 없어요.");
        return void queryClient.invalidateQueries({ queryKey: ownerQueryKeys.myBars });
      case "BAR_NOT_FOUND":
        guard.release();
        void queryClient.invalidateQueries({ queryKey: ownerQueryKeys.myBars });
        return void navigate("/bars", { replace: true });
      default:
        return setError(errorMessage(failure));
    }
  }

  const address = fullAddress(form);
  return (
    <>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          send();
        }}
      >
        <fieldset className={[styles.screen, styles.fieldset].join(" ")} disabled={request.isPending}>
          <p className={styles.hint}>운영자가 확인한 뒤에 손님 화면과 지도에 반영돼요. 그동안은 지금 정보가 그대로 보여요.</p>

          <TextField
            label="매장명"
            value={form.name}
            hint={`${characterCount(form.name.trim())}/${MAX_NAME}`}
            error={fieldError("name")}
            onChange={(event) => change({ name: event.currentTarget.value }, "name")}
          />

          <section className={styles.section} aria-labelledby="bar-address-title">
            <h2 id="bar-address-title" className={styles.sectionTitle}>
              주소
            </h2>
            <SummaryRow label="지금 주소" value={opened.address} />
            {form.place ? (
              <div className={styles.picked}>
                <SummaryRow label="바꿀 주소" value={address ?? ""} />
                <Button variant="text" onClick={() => change({ place: null, detail: "" }, "address")}>
                  주소는 그대로 두기
                </Button>
              </div>
            ) : null}
            <TextField
              label="주소 검색"
              value={query}
              placeholder="도로명 주소 또는 건물명 입력"
              onChange={(event) => editQuery(event.currentTarget.value)}
              onKeyDown={(event) => {
                // Enter searches instead of sending the form; not the Enter that ends an IME composition.
                if (event.key !== "Enter" || event.nativeEvent.isComposing || event.keyCode === 229) return;
                event.preventDefault();
                if (query.trim() !== "" && !searching) void search();
              }}
            />
            <Button variant="secondary" busy={searching} disabled={query.trim() === ""} onClick={() => void search()}>
              주소 검색
            </Button>
            {searchError ? (
              <p className={styles.error} role="alert">
                {searchError}
              </p>
            ) : null}
            {results?.length ? (
              <ul className={styles.results} aria-label="주소 검색 결과">
                {results.map((result) => (
                  <li key={result.address}>
                    <button
                      type="button"
                      className={styles.result}
                      onClick={() => {
                        change({ place: result }, "address");
                        setResults(null);
                      }}
                    >
                      <span>{result.address}</span>
                      {result.label ? <span className={styles.hint}>{result.label}</span> : null}
                    </button>
                  </li>
                ))}
              </ul>
            ) : null}
            {form.place ? (
              <TextField
                label="상세 주소"
                value={form.detail}
                maxLength={200}
                placeholder="예: 2층"
                error={fieldError("address")}
                onChange={(event) => change({ detail: event.currentTarget.value }, "address")}
              />
            ) : fieldError("address") ? (
              <p className={styles.error} role="alert">
                {fieldError("address")}
              </p>
            ) : null}
          </section>

          <TextField
            label="전화번호"
            value={form.phone}
            type="tel"
            placeholder="비우면 매장 번호를 지워요"
            hint={
              form.phone.trim() === "" && opened.phone !== null
                ? "번호를 지우면, 사장님이 공개에 동의한 연락처가 있을 때 그 번호가 손님에게 대신 보여요."
                : "손님이 매장에 연락할 번호예요."
            }
            error={fieldError("phone")}
            // OwnerInfoHtmlV4Screen.kt: at most 30 characters.
            onChange={(event) => change({ phone: event.currentTarget.value.slice(0, 30) }, "phone")}
          />

          {error ? (
            <p className={styles.error} role="alert">
              {error}
            </p>
          ) : null}
          <Button type="submit" busy={request.isPending}>
            변경 요청 보내기
          </Button>
        </fieldset>
      </form>

      <BottomSheet open={guard.asking} title="변경 요청을 그만둘까요?" onClose={guard.stay}>
        <p className={styles.sheetText}>입력한 내용은 사라지고 매장 정보는 그대로예요.</p>
        <div className={styles.actions}>
          <Button variant="secondary" onClick={guard.stay}>
            계속 입력
          </Button>
          <Button onClick={guard.leave}>그만두기</Button>
        </div>
      </BottomSheet>
    </>
  );
}
