import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { searchAddress } from "../application/kakaoAddress";
import type { BarChangeRequest } from "../owner/queries";
import { bar, errorBody, ME, useOwnerApi } from "../test/api";
import { renderOwnerWeb } from "../test/render";
import { server } from "../test/server";

vi.mock("../application/kakaoAddress", () => ({ searchAddress: vi.fn() }));

const BAR_ID = "22222222-2222-4222-8222-222222222222";
const user = () => userEvent.setup();
const title = (name: string) => screen.findByRole("heading", { level: 1, name });
const PLACE = { address: "서울특별시 관악구 신림로 2", label: "신림 몰트 하우스", latitude: 37.484102, longitude: 126.929815 };
const THE_BAR = bar(BAR_ID, "관악 위스키 바", { phone: "02-555-1234", customerPhone: "02-555-1234", customerPhoneSource: "bar" });

function changeRequest(status: BarChangeRequest["status"], extra: Partial<BarChangeRequest> = {}): BarChangeRequest {
  return {
    changeRequestId: crypto.randomUUID(),
    barId: BAR_ID,
    status,
    requested: { name: "신림 몰트 하우스", address: null, latitude: null, longitude: null, phone: null, phoneRemoved: false },
    current: {
      name: THE_BAR.name,
      address: THE_BAR.address,
      latitude: THE_BAR.latitude,
      longitude: THE_BAR.longitude,
      phone: THE_BAR.phone,
      status: "active",
    },
    requestedBy: { userId: ME.userId, email: ME.email, displayName: ME.displayName },
    rejectionReason: null,
    reviewedAt: null,
    canceledAt: null,
    dismissedAt: null,
    createdAt: "2026-12-01T03:00:00Z",
    ...extra,
  };
}

/**
 * The owner's bar on a server that keeps its change requests (spec 3.20): POST makes a pending one unless one is
 * pending (409) or nothing differs (422 NO_CHANGES), and cancel ends a pending one.
 */
function changeServer(initial: BarChangeRequest[] = []) {
  let items = [...initial];
  const sent: Record<string, unknown>[] = [];
  const dismissed: string[] = [];
  const reads = { requests: 0, bar: 0 };
  useOwnerApi({ bars: [THE_BAR] });
  server.use(
    http.get("/api/bars/:barId", () => {
      reads.bar++;
      return HttpResponse.json(THE_BAR);
    }),
    http.get("/api/bars/:barId/change-requests", () => {
      reads.requests++;
      // An owner does not get the requests they hid (spec 3.20.3).
      return HttpResponse.json({ items: items.filter((item) => item.dismissedAt === null) });
    }),
    http.post("/api/bars/:barId/change-requests", async ({ request }) => {
      const body = (await request.json()) as Record<string, unknown>;
      sent.push(body);
      if (items[0]?.status === "pending") {
        return HttpResponse.json(
          { error: { ...errorBody("BAR_CHANGE_REQUEST_EXISTS").error, details: { changeRequestId: items[0].changeRequestId } } },
          { status: 409 },
        );
      }
      const created = changeRequest("pending", {
        requested: {
          name: (body.name as string) ?? null,
          address: (body.address as string) ?? null,
          latitude: (body.latitude as number) ?? null,
          longitude: (body.longitude as number) ?? null,
          phone: (body.phone as string | null | undefined) ?? null,
          phoneRemoved: "phone" in body && body.phone === null,
        },
      });
      items = [created, ...items];
      return HttpResponse.json(created, { status: 201 });
    }),
    http.post("/api/bar-change-requests/:changeRequestId/cancel", ({ params }) => {
      const found = items.find((item) => item.changeRequestId === params.changeRequestId);
      if (!found) return HttpResponse.json(errorBody("BAR_CHANGE_REQUEST_NOT_FOUND"), { status: 404 });
      if (found.status !== "pending") return HttpResponse.json(errorBody("INVALID_CHANGE_REQUEST_STATE"), { status: 409 });
      const canceled = { ...found, status: "canceled" as const, canceledAt: "2026-12-01T04:00:00Z" };
      items = items.map((item) => (item === found ? canceled : item));
      return HttpResponse.json(canceled);
    }),
    // Spec 3.20.9: hides this request and every older rejected or canceled one; 204 without a body.
    http.post("/api/bar-change-requests/:changeRequestId/dismiss", ({ params }) => {
      const index = items.findIndex((item) => item.changeRequestId === params.changeRequestId);
      if (index < 0) return HttpResponse.json(errorBody("BAR_CHANGE_REQUEST_NOT_FOUND"), { status: 404 });
      if (!["rejected", "canceled"].includes(items[index]!.status)) {
        return HttpResponse.json(errorBody("INVALID_CHANGE_REQUEST_STATE"), { status: 409 });
      }
      dismissed.push(String(params.changeRequestId));
      items = items.map((item, at) =>
        at >= index && ["rejected", "canceled"].includes(item.status) && item.dismissedAt === null
          ? { ...item, dismissedAt: "2026-12-02T04:00:00Z" }
          : item,
      );
      return new HttpResponse(null, { status: 204 });
    }),
  );
  return {
    sent,
    dismissed,
    reads,
    /** What an operator does meanwhile. */
    replace: (next: BarChangeRequest[]) => {
      items = next;
    },
  };
}

const basics = () => screen.findByRole("region", { name: "기본 정보" });

beforeEach(() => {
  vi.mocked(searchAddress).mockReset();
});

describe("the change request on the info screen (spec 3.20.3)", () => {
  it("offers to ask for a change while none is in review", async () => {
    changeServer();
    const { router } = renderOwnerWeb(`/bars/${BAR_ID}/info`);

    const link = await within(await basics()).findByRole("link", { name: "기본 정보 변경 요청" });
    expect(await basics()).toHaveTextContent("매장명관악 위스키 바");
    await user().click(link);

    await title("기본 정보 변경 요청");
    expect(router.state.location.pathname).toBe(`/owner/bars/${BAR_ID}/info/change`);
  });

  it("shows the request in review and cancels it", async () => {
    const pending = changeRequest("pending", {
      requested: {
        name: "신림 몰트 하우스",
        address: "서울특별시 관악구 신림로 2 3층",
        latitude: 37.48,
        longitude: 126.93,
        phone: null,
        phoneRemoved: false,
      },
    });
    const api = changeServer([pending]);
    const u = user();
    renderOwnerWeb(`/bars/${BAR_ID}/info`);

    const review = await screen.findByRole("group", { name: "검토 중인 변경 요청" });
    expect(review).toHaveTextContent("검토 중");
    expect(review).toHaveTextContent("매장명: 신림 몰트 하우스");
    expect(review).toHaveTextContent("주소: 서울특별시 관악구 신림로 2 3층");
    expect(review).toHaveTextContent("12월 1일 요청");
    expect(within(await basics()).queryByRole("link", { name: "기본 정보 변경 요청" })).not.toBeInTheDocument();

    await u.click(within(review).getByRole("button", { name: "변경 요청 취소" }));
    const sheet = await screen.findByRole("dialog", { name: "변경 요청을 취소할까요?" });
    await u.click(within(sheet).getByRole("button", { name: "취소하기" }));

    expect(await screen.findByText("변경 요청을 취소했어요.")).toBeInTheDocument();
    expect(await within(await basics()).findByRole("link", { name: "기본 정보 변경 요청" })).toBeInTheDocument();
    expect(api.reads.requests).toBeGreaterThan(1);
  });

  it("says so when an operator handled the request before the cancel (409), and reads the bar again", async () => {
    const pending = changeRequest("pending");
    const api = changeServer([pending]);
    const u = user();
    renderOwnerWeb(`/bars/${BAR_ID}/info`);
    const review = await screen.findByRole("group", { name: "검토 중인 변경 요청" });
    const barReads = api.reads.bar;
    api.replace([{ ...pending, status: "approved", reviewedAt: "2026-12-01T04:00:00Z" }]);

    await u.click(within(review).getByRole("button", { name: "변경 요청 취소" }));
    await u.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "취소하기" }));

    expect(await screen.findByText("운영자가 이미 처리한 요청이에요. 지금 상태를 다시 불러왔어요.")).toBeInTheDocument();
    await waitFor(() => expect(api.reads.bar).toBeGreaterThan(barReads));
    expect(screen.queryByRole("group", { name: "검토 중인 변경 요청" })).not.toBeInTheDocument();
  });

  it("says why the last request was rejected", async () => {
    changeServer([changeRequest("rejected", { rejectionReason: "간판의 업장명과 달라요.", reviewedAt: "2026-12-01T04:00:00Z" })]);
    renderOwnerWeb(`/bars/${BAR_ID}/info`);

    expect(await within(await basics()).findByText("지난 변경 요청이 반려됐어요. 사유: 간판의 업장명과 달라요.")).toBeInTheDocument();
    expect(within(await basics()).getByRole("link", { name: "기본 정보 변경 요청" })).toBeInTheDocument();
  });

  it("closes a rejection for good, with the older ones, so no older reason comes back (spec 3.20.9)", async () => {
    const older = changeRequest("rejected", { rejectionReason: "예전 사유", createdAt: "2026-11-01T03:00:00Z" });
    const newest = changeRequest("rejected", { rejectionReason: "간판의 업장명과 달라요." });
    const api = changeServer([newest, older]);
    renderOwnerWeb(`/bars/${BAR_ID}/info`);

    const rejected = await screen.findByRole("group", { name: "반려된 변경 요청" });
    expect(rejected).toHaveTextContent("매장명: 신림 몰트 하우스");
    await user().click(within(rejected).getByRole("button", { name: "확인했어요" }));

    await waitFor(() => expect(screen.queryByRole("group", { name: "반려된 변경 요청" })).not.toBeInTheDocument());
    expect(api.dismissed).toEqual([newest.changeRequestId]);
    expect(screen.queryByText(/예전 사유/)).not.toBeInTheDocument();
    expect(within(await basics()).getByRole("link", { name: "기본 정보 변경 요청" })).toBeInTheDocument();
  });

  it("says so when the rejection is gone before it is closed, and reads the requests again", async () => {
    const api = changeServer([changeRequest("rejected", { rejectionReason: "사유" })]);
    renderOwnerWeb(`/bars/${BAR_ID}/info`);
    const rejected = await screen.findByRole("group", { name: "반려된 변경 요청" });
    api.replace([]);

    await user().click(within(rejected).getByRole("button", { name: "확인했어요" }));

    expect(await screen.findByText("운영자가 이미 처리한 요청이에요. 지금 상태를 다시 불러왔어요.")).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByRole("group", { name: "반려된 변경 요청" })).not.toBeInTheDocument());
  });

  it("shows the bar's phone and a requested phone in review", async () => {
    changeServer([changeRequest("pending", { requested: { name: null, address: null, latitude: null, longitude: null, phone: null, phoneRemoved: true } })]);
    renderOwnerWeb(`/bars/${BAR_ID}/info`);

    expect(await basics()).toHaveTextContent("전화번호02-555-1234");
    expect(await screen.findByRole("group", { name: "검토 중인 변경 요청" })).toHaveTextContent("전화번호 삭제");
  });

  it("keeps the form when the requests cannot be read, and retries on request", async () => {
    let failures = 1;
    changeServer();
    server.use(
      http.get("/api/bars/:barId/change-requests", () =>
        failures-- > 0 ? HttpResponse.json(errorBody("INTERNAL_ERROR"), { status: 500 }) : HttpResponse.json({ items: [] }),
      ),
    );
    renderOwnerWeb(`/bars/${BAR_ID}/info`);

    const region = await basics();
    expect(await within(region).findByText(/변경 요청 상태를 불러오지 못했어요/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "저장하기" })).toBeInTheDocument();
    await user().click(within(region).getByRole("button", { name: "다시 시도" }));

    expect(await within(region).findByRole("link", { name: "기본 정보 변경 요청" })).toBeInTheDocument();
  });
});

describe("asking for a change (/bars/:barId/info/change, spec 3.20.2)", () => {
  async function openChange() {
    const view = renderOwnerWeb(`/bars/${BAR_ID}/info/change`);
    await title("기본 정보 변경 요청");
    await screen.findByRole("button", { name: "변경 요청 보내기" });
    return view;
  }

  it("sends a new name and shows it in review", async () => {
    const api = changeServer();
    const u = user();
    const { router } = await openChange();

    const name = screen.getByLabelText("매장명");
    expect(name).toHaveValue("관악 위스키 바");
    await u.clear(name);
    await u.type(name, " 신림 몰트 하우스 ");
    await u.click(screen.getByRole("button", { name: "변경 요청 보내기" }));

    await title("매장 정보 관리");
    expect(router.state.location.pathname).toBe(`/owner/bars/${BAR_ID}/info`);
    expect(api.sent).toEqual([{ name: "신림 몰트 하우스" }]);
    expect(await screen.findByRole("group", { name: "검토 중인 변경 요청" })).toHaveTextContent("매장명: 신림 몰트 하우스");
  });

  it("sends a searched address with its floor and coordinates", async () => {
    vi.mocked(searchAddress).mockResolvedValueOnce([PLACE]);
    const api = changeServer();
    const u = user();
    await openChange();

    await u.type(screen.getByLabelText("주소 검색"), "신림로 2");
    await u.click(screen.getByRole("button", { name: "주소 검색" }));
    await u.click(await screen.findByRole("button", { name: /서울특별시 관악구 신림로 2/ }));
    await u.type(screen.getByLabelText("상세 주소"), "3층");
    expect(screen.getByRole("region", { name: "주소" })).toHaveTextContent("바꿀 주소서울특별시 관악구 신림로 2 3층");
    await u.click(screen.getByRole("button", { name: "변경 요청 보내기" }));

    await title("매장 정보 관리");
    expect(vi.mocked(searchAddress).mock.calls[0]?.[1]).toBe("신림로 2");
    expect(api.sent).toEqual([{ address: "서울특별시 관악구 신림로 2 3층", latitude: 37.484102, longitude: 126.929815 }]);
  });

  it("drops the answer of a search whose text was edited before it came back", async () => {
    let answer: ((found: (typeof PLACE)[]) => void) | null = null;
    vi.mocked(searchAddress).mockImplementationOnce(() => new Promise((resolve) => (answer = resolve)));
    changeServer();
    const u = user();
    await openChange();
    const field = screen.getByLabelText("주소 검색");

    await u.type(field, "신림로 2");
    await u.click(screen.getByRole("button", { name: "주소 검색" }));
    await waitFor(() => expect(answer).not.toBeNull());
    await u.type(field, "0");
    answer!([PLACE]);

    await waitFor(() => expect(screen.getByRole("button", { name: "주소 검색" })).toBeEnabled());
    expect(field).toHaveValue("신림로 20");
    expect(screen.queryByRole("list", { name: "주소 검색 결과" })).not.toBeInTheDocument();
  });

  it("clears the results when the search text changes", async () => {
    vi.mocked(searchAddress).mockResolvedValueOnce([PLACE]);
    changeServer();
    const u = user();
    await openChange();
    const field = screen.getByLabelText("주소 검색");

    await u.type(field, "신림로 2");
    await u.click(screen.getByRole("button", { name: "주소 검색" }));
    expect(await screen.findByRole("list", { name: "주소 검색 결과" })).toBeInTheDocument();
    await u.type(field, "0");

    expect(screen.queryByRole("list", { name: "주소 검색 결과" })).not.toBeInTheDocument();
  });

  it("keeps the address after picking one is undone", async () => {
    vi.mocked(searchAddress).mockResolvedValueOnce([PLACE]);
    changeServer();
    const u = user();
    await openChange();

    await u.type(screen.getByLabelText("주소 검색"), "신림로 2");
    await u.click(screen.getByRole("button", { name: "주소 검색" }));
    await u.click(await screen.findByRole("button", { name: /서울특별시 관악구 신림로 2/ }));
    await u.click(screen.getByRole("button", { name: "주소는 그대로 두기" }));
    await u.click(screen.getByRole("button", { name: "변경 요청 보내기" }));

    expect(await screen.findByText("지금 매장 정보와 같아요. 바꿀 매장명, 주소나 전화번호를 입력해 주세요.")).toBeInTheDocument();
    expect(screen.queryByLabelText("상세 주소")).not.toBeInTheDocument();
  });

  it("sends a new phone, or null to remove it", async () => {
    const api = changeServer();
    const u = user();
    await openChange();

    const phone = screen.getByLabelText("전화번호");
    expect(phone).toHaveValue("02-555-1234");
    await u.clear(phone);
    await u.type(phone, " 02-777-8888 ");
    await u.click(screen.getByRole("button", { name: "변경 요청 보내기" }));

    await title("매장 정보 관리");
    expect(api.sent).toEqual([{ phone: "02-777-8888" }]);
    expect(await screen.findByRole("group", { name: "검토 중인 변경 요청" })).toHaveTextContent("전화번호: 02-777-8888");
  });

  it("asks to remove the phone when it is cleared, and says what customers then see", async () => {
    const api = changeServer();
    const u = user();
    await openChange();

    await u.clear(screen.getByLabelText("전화번호"));
    expect(screen.getByLabelText("전화번호")).toHaveAccessibleDescription(
      "번호를 지우면, 사장님이 공개에 동의한 연락처가 있을 때 그 번호가 손님에게 대신 보여요.",
    );
    await u.click(screen.getByRole("button", { name: "변경 요청 보내기" }));

    await title("매장 정보 관리");
    expect(api.sent).toEqual([{ phone: null }]);
    expect(await screen.findByRole("group", { name: "검토 중인 변경 요청" })).toHaveTextContent("전화번호 삭제");
  });

  it("keeps a stored phone the app's rule refuses until it is edited", async () => {
    // An operator may store any phone up to 30 characters (spec 3.7); the app's rule applies to new input.
    useOwnerApi({ bars: [THE_BAR] });
    changeServer();
    server.use(http.get("/api/bars/:barId", () => HttpResponse.json({ ...THE_BAR, phone: "02-123 내선 4" })));
    const u = user();
    await openChange();

    expect(screen.queryByText("전화번호는 숫자와 전화번호 기호만 입력해 주세요.")).not.toBeInTheDocument();
    await u.type(screen.getByLabelText("전화번호"), "0");
    expect(screen.getByText("전화번호는 숫자와 전화번호 기호만 입력해 주세요.")).toBeInTheDocument();
  });

  it("sends nothing when nothing differs", async () => {
    const api = changeServer();
    await openChange();

    await user().click(screen.getByRole("button", { name: "변경 요청 보내기" }));

    expect(await screen.findByText("지금 매장 정보와 같아요. 바꿀 매장명, 주소나 전화번호를 입력해 주세요.")).toBeInTheDocument();
    expect(api.sent).toEqual([]);
  });

  it("says the address cannot change without the search, while the name still can", async () => {
    vi.mocked(searchAddress).mockRejectedValueOnce(new Error("주소 검색을 쓸 수 없어요. 주소를 직접 입력해 주세요."));
    changeServer();
    const u = user();
    await openChange();

    await u.type(screen.getByLabelText("주소 검색"), "신림로 2");
    await u.click(screen.getByRole("button", { name: "주소 검색" }));

    expect(await screen.findByText("지금은 주소 검색을 쓸 수 없어서 주소를 바꿀 수 없어요. 매장명은 바꿀 수 있어요.")).toBeInTheDocument();
    expect(screen.getByLabelText("매장명")).toBeEnabled();
  });

  it("shows the server's field errors (422) and the empty-name rule", async () => {
    const api = changeServer();
    server.use(
      http.post("/api/bars/:barId/change-requests", () =>
        HttpResponse.json(
          { error: { code: "VALIDATION_FAILED", message: "입력값을 확인해 주세요.", details: null, fieldErrors: [{ path: "name", code: "STRING_TOO_LONG", message: "" }] } },
          { status: 422 },
        ),
      ),
    );
    const u = user();
    await openChange();

    const name = screen.getByLabelText("매장명");
    await u.clear(name);
    expect(await screen.findByText("매장명을 입력해 주세요.")).toBeInTheDocument();
    await u.type(name, "새 이름");
    await u.click(screen.getByRole("button", { name: "변경 요청 보내기" }));

    expect(await screen.findByText("너무 길어요.")).toBeInTheDocument();
    expect(api.sent).toEqual([]);
  });

  it("shows the request already in review instead of the form", async () => {
    changeServer([changeRequest("pending")]);
    renderOwnerWeb(`/bars/${BAR_ID}/info/change`);

    expect(await screen.findByRole("group", { name: "검토 중인 변경 요청" })).toHaveTextContent("이미 보낸 변경 요청이 있어요.");
    expect(screen.queryByRole("button", { name: "변경 요청 보내기" })).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "매장 정보 관리로" })).toBeInTheDocument();
  });

  it("shows the request in review when one was sent from elsewhere meanwhile (409)", async () => {
    const api = changeServer();
    const u = user();
    await openChange();
    api.replace([changeRequest("pending", { requested: { name: "다른 이름", address: null, latitude: null, longitude: null, phone: null, phoneRemoved: false } })]);

    await u.type(screen.getByLabelText("매장명"), " 2호점");
    await u.click(screen.getByRole("button", { name: "변경 요청 보내기" }));

    expect(await screen.findByRole("group", { name: "검토 중인 변경 요청" })).toHaveTextContent("매장명: 다른 이름");
  });

  it("asks before leaving a typed change", async () => {
    changeServer();
    const u = user();
    const { router } = await openChange();

    await u.type(screen.getByLabelText("매장명"), " 2호점");
    await u.click(screen.getByRole("button", { name: "뒤로" }));
    const sheet = await screen.findByRole("dialog", { name: "변경 요청을 그만둘까요?" });
    await u.click(within(sheet).getByRole("button", { name: "그만두기" }));

    await title("매장 정보 관리");
    expect(router.state.location.pathname).toBe(`/owner/bars/${BAR_ID}/info`);
  });
});
