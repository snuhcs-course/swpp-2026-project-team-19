import { describe, expect, it } from "vitest";
import type { BarChangeRequest } from "../owner/queries";
import {
  barChangeBody,
  barChangeErrors,
  changeFieldOfPath,
  changeFormFromBar,
  fullAddress,
  hasChangeEdits,
  inReview,
  lastRejected,
  requestedLines,
} from "./barChange";

const BAR = { name: "관악 위스키 바", address: "서울특별시 관악구 관악로 1", phone: "02-555-1234" };
const PLACE = { address: "서울특별시 관악구 신림로 2", label: null, latitude: 37.484102, longitude: 126.929815 };

function request(status: BarChangeRequest["status"], requested: Partial<BarChangeRequest["requested"]> = {}): BarChangeRequest {
  return {
    changeRequestId: crypto.randomUUID(),
    status,
    requested: { name: null, address: null, latitude: null, longitude: null, phone: null, phoneRemoved: false, ...requested },
  } as BarChangeRequest;
}

describe("the change request body (spec 3.20.2)", () => {
  it("is empty for the bar as it is", () => {
    const form = changeFormFromBar(BAR);

    expect(barChangeBody(BAR, form)).toEqual({});
    expect(hasChangeEdits(BAR, form)).toBe(false);
  });

  it("sends a new name trimmed, and not a name equal to the bar's after trimming", () => {
    expect(barChangeBody(BAR, { ...changeFormFromBar(BAR), name: "  신림 몰트 하우스 " })).toEqual({ name: "신림 몰트 하우스" });
    expect(barChangeBody(BAR, { ...changeFormFromBar(BAR), name: " 관악 위스키 바 " })).toEqual({});
  });

  it("sends a picked address with its detail and coordinates", () => {
    const form = { ...changeFormFromBar(BAR), place: PLACE, detail: " 3층 " };

    expect(fullAddress(form)).toBe("서울특별시 관악구 신림로 2 3층");
    expect(barChangeBody(BAR, form)).toEqual({
      address: "서울특별시 관악구 신림로 2 3층",
      latitude: 37.484102,
      longitude: 126.929815,
    });
    expect(hasChangeEdits(BAR, form)).toBe(true);
  });

  it("checks the name and the address length", () => {
    expect(barChangeErrors({ ...changeFormFromBar(BAR), name: "  " }, changeFormFromBar(BAR))).toEqual({ name: "매장명을 입력해 주세요." });
    expect(barChangeErrors({ ...changeFormFromBar(BAR), name: "가".repeat(151) }, changeFormFromBar(BAR))).toEqual({ name: "매장명은 150자 이하여야 해요." });
    expect(barChangeErrors({ ...changeFormFromBar(BAR), place: PLACE, detail: "가".repeat(490) }, changeFormFromBar(BAR))).toEqual({
      address: "주소는 500자 이하여야 해요.",
    });
    expect(barChangeErrors(changeFormFromBar(BAR), changeFormFromBar(BAR))).toEqual({});
  });

  it("sends a new phone trimmed, a cleared phone as null, and the bar's own phone not at all", () => {
    expect(barChangeBody(BAR, { ...changeFormFromBar(BAR), phone: " 02-111-2222 " })).toEqual({ phone: "02-111-2222" });
    expect(barChangeBody(BAR, { ...changeFormFromBar(BAR), phone: "  " })).toEqual({ phone: null });
    expect(barChangeBody(BAR, { ...changeFormFromBar(BAR), phone: " 02-555-1234 " })).toEqual({});
    // A bar without a phone: empty is no change.
    const none = { ...BAR, phone: null };
    expect(changeFormFromBar(none).phone).toBe("");
    expect(barChangeBody(none, changeFormFromBar(none))).toEqual({});
    expect(hasChangeEdits(BAR, { ...changeFormFromBar(BAR), phone: "" })).toBe(true);
  });

  it("checks the phone as the app's bar form does, once edited", () => {
    const opened = changeFormFromBar({ ...BAR, phone: "02-123 내선 4" });
    expect(barChangeErrors(opened, opened)).toEqual({});
    expect(barChangeErrors({ ...opened, phone: "02-123 내선 5" }, opened).phone).toBeDefined();
  });

  it("puts a coordinate error under the address", () => {
    expect(["name", "address", "latitude", "longitude", "phone", ""].map(changeFieldOfPath)).toEqual([
      "name",
      "address",
      "address",
      "address",
      "phone",
      null,
    ]);
  });
});

describe("the requests shown (spec 3.20.3)", () => {
  it("is in review only while the newest request is pending", () => {
    const pending = request("pending");

    expect(inReview([pending, request("rejected")])).toBe(pending);
    expect(inReview([request("approved"), pending])).toBeNull();
    expect(inReview([])).toBeNull();
  });

  it("says why only while the newest request is the rejected one", () => {
    const rejected = request("rejected");

    expect(lastRejected([rejected])).toBe(rejected);
    expect(lastRejected([request("canceled"), rejected])).toBeNull();
  });

  it("lists what a request asks for, a pin move without an address included", () => {
    expect(requestedLines(request("pending", { name: "새 이름", address: "새 주소", latitude: 37.5, longitude: 127 }))).toEqual([
      "매장명: 새 이름",
      "주소: 새 주소",
    ]);
    expect(requestedLines(request("pending", { latitude: 37.5, longitude: 127 }))).toEqual(["지도 위치 조정"]);
    expect(requestedLines(request("pending", { phone: "02-111-2222" }))).toEqual(["전화번호: 02-111-2222"]);
    expect(requestedLines(request("pending", { phoneRemoved: true }))).toEqual(["전화번호 삭제"]);
  });
});
