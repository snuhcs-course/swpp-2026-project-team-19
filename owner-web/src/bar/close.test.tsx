import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import type { ClosedBarCard, MyBars } from "../owner/queries";
import { bar, errorBody, useOwnerApi } from "../test/api";
import { renderOwnerWeb } from "../test/render";
import { server } from "../test/server";

const BAR_ID = "22222222-2222-4222-8222-222222222222";
const THE_BAR = bar(BAR_ID, "관악 위스키 바");
const CARD: ClosedBarCard = { barId: BAR_ID, name: "관악 위스키 바", closedAt: "2026-12-02T09:00:00Z" };
const user = () => userEvent.setup();
const title = (name: string) => screen.findByRole("heading", { level: 1, name });

/**
 * The owner's bar on a server that keeps closing (spec 3.21.1): closing ends the ownership, so the bar leaves
 * `items` and comes back as a closed-bar card; hiding the card removes it (3.21.3).
 */
function closeServer({ closedBars = [] as ClosedBarCard[], answer }: { closedBars?: ClosedBarCard[]; answer?: () => Response } = {}) {
  let state: MyBars = { items: [THE_BAR], closedBars };
  const calls = { close: 0, hide: [] as string[] };
  useOwnerApi({ bars: [THE_BAR] });
  server.use(
    http.get("/api/me/bars", () => HttpResponse.json(state)),
    http.post("/api/bars/:barId/close", () => {
      calls.close++;
      const custom = answer?.();
      if (custom) return custom;
      state = { items: [], closedBars: [CARD, ...state.closedBars] };
      return HttpResponse.json({ ...THE_BAR, status: "closed", owner: null, closedAt: CARD.closedAt });
    }),
    http.post("/api/me/closed-bars/:barId/hide", ({ params }) => {
      calls.hide.push(String(params.barId));
      if (!state.closedBars.some((card) => card.barId === params.barId)) {
        return HttpResponse.json(errorBody("CLOSED_BAR_NOT_FOUND"), { status: 404 });
      }
      state = { ...state, closedBars: state.closedBars.filter((card) => card.barId !== params.barId) };
      return new HttpResponse(null, { status: 204 });
    }),
  );
  return {
    calls,
    /** What happens elsewhere meanwhile. */
    set: (next: MyBars) => {
      state = next;
    },
  };
}

async function openClose() {
  const view = renderOwnerWeb(`/bars/${BAR_ID}/close`);
  await title("매장 폐업");
  await screen.findByRole("checkbox", { name: "위 내용을 확인했어요" });
  return view;
}

async function closeIt(u: ReturnType<typeof user>) {
  await u.click(screen.getByRole("checkbox", { name: "위 내용을 확인했어요" }));
  await u.click(screen.getByRole("button", { name: "폐업 처리하기" }));
  await u.click(within(await screen.findByRole("dialog", { name: "정말 폐업할까요?" })).getByRole("button", { name: "폐업하기" }));
}

describe("closing the bar (/bars/:barId/close, spec 3.21.1)", () => {
  it("is reached from the bar home", async () => {
    closeServer();
    const { router } = renderOwnerWeb(`/bars/${BAR_ID}`);

    await user().click(await screen.findByRole("link", { name: "매장 폐업" }));

    await title("매장 폐업");
    expect(router.state.location.pathname).toBe(`/owner/bars/${BAR_ID}/close`);
  });

  it("closes only after the owner confirms twice, then shows the closed bar on the bar list", async () => {
    const api = closeServer();
    const u = user();
    const { router } = await openClose();

    expect(screen.getByRole("region", { name: "폐업 안내" })).toHaveTextContent("사장님이 되돌릴 수 없어요.");
    expect(screen.getByRole("button", { name: "폐업 처리하기" })).toBeDisabled();
    await u.click(screen.getByRole("checkbox", { name: "위 내용을 확인했어요" }));
    await u.click(screen.getByRole("button", { name: "폐업 처리하기" }));
    await u.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "닫기" }));
    expect(api.calls.close).toBe(0);

    await u.click(screen.getByRole("button", { name: "폐업 처리하기" }));
    await u.click(within(await screen.findByRole("dialog", { name: "정말 폐업할까요?" })).getByRole("button", { name: "폐업하기" }));

    await title("내 매장");
    expect(router.state.location.pathname).toBe("/owner/bars");
    expect(screen.getByRole("status")).toHaveTextContent("폐업 처리했어요. 내 매장 목록에 폐업한 매장으로 남아요.");
    const card = within(await screen.findByRole("list", { name: "폐업한 매장 목록" })).getByRole("article", { name: "관악 위스키 바" });
    expect(card).toHaveTextContent("12월 2일 폐업");
    expect(within(card).queryByRole("link")).not.toBeInTheDocument();
    expect(screen.getByText("지금 관리하는 매장이 없어요.")).toBeInTheDocument();
    expect(api.calls.close).toBe(1);
  });

  it("goes to the bar list when the owner is no longer the owner (403), as after a close whose answer was lost", async () => {
    const api = closeServer({ answer: () => HttpResponse.json(errorBody("FORBIDDEN"), { status: 403 }) });
    const u = user();
    await openClose();
    api.set({ items: [], closedBars: [CARD] });

    await closeIt(u);

    await title("내 매장");
    expect(screen.getByRole("status")).toHaveTextContent("이 매장은 더 이상 관리하지 않아요.");
    expect(await screen.findByRole("list", { name: "폐업한 매장 목록" })).toHaveTextContent("관악 위스키 바");
  });

  it("stays with the error when the server fails, and closes on the next try", async () => {
    let failures = 1;
    const api = closeServer({
      answer: () => (failures-- > 0 ? HttpResponse.json(errorBody("INTERNAL_ERROR"), { status: 500 }) : (undefined as unknown as Response)),
    });
    const u = user();
    await openClose();

    await closeIt(u);

    expect(await screen.findByRole("alert")).toHaveTextContent("서버에서 문제가 생겼어요.");
    await u.click(screen.getByRole("button", { name: "폐업 처리하기" }));
    await u.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "폐업하기" }));

    await title("내 매장");
    expect(api.calls.close).toBe(2);
  });
});

describe("closed-bar cards (/bars, spec 3.21.3)", () => {
  it("removes a card from the list", async () => {
    const api = closeServer({ closedBars: [CARD] });
    renderOwnerWeb("/bars");

    const list = await screen.findByRole("list", { name: "폐업한 매장 목록" });
    await user().click(within(list).getByRole("button", { name: "목록에서 삭제" }));

    await waitFor(() => expect(screen.queryByRole("list", { name: "폐업한 매장 목록" })).not.toBeInTheDocument());
    expect(api.calls.hide).toEqual([BAR_ID]);
    // The managed bar is still there.
    expect(screen.getByRole("list", { name: "내 매장 목록" })).toHaveTextContent("관악 위스키 바");
  });

  it("says so when the card is already gone, and reads the list again", async () => {
    const api = closeServer({ closedBars: [CARD] });
    renderOwnerWeb("/bars");
    const list = await screen.findByRole("list", { name: "폐업한 매장 목록" });
    api.set({ items: [THE_BAR], closedBars: [] });

    await user().click(within(list).getByRole("button", { name: "목록에서 삭제" }));

    expect(await screen.findByText("이미 정리된 매장이에요. 목록을 다시 불러왔어요.")).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByRole("list", { name: "폐업한 매장 목록" })).not.toBeInTheDocument());
  });

  it("sends an owner left with only a closed bar to the bar list", async () => {
    const api = closeServer({ closedBars: [CARD] });
    api.set({ items: [], closedBars: [CARD] });
    const { router } = renderOwnerWeb("/");

    await title("내 매장");
    expect(router.state.location.pathname).toBe("/owner/bars");
    expect(await screen.findByRole("list", { name: "폐업한 매장 목록" })).toHaveTextContent("관악 위스키 바");
  });
});
