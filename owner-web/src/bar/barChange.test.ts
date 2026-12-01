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

const BAR = { name: "관악 위스키 바", address: "서울특별시 관악구 관악로 1" };
const PLACE = { address: "서울특별시 관악구 신림로 2", label: null, latitude: 37.484102, longitude: 126.929815 };

function request(status: BarChangeRequest["status"], requested: Partial<BarChangeRequest["requested"]> = {}): BarChangeRequest {
  return {
    changeRequestId: crypto.randomUUID(),
    status,
    requested: { name: null, address: null, latitude: null, longitude: null, ...requested },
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
    expect(barChangeErrors({ ...changeFormFromBar(BAR), name: "  " })).toEqual({ name: "매장명을 입력해 주세요." });
    expect(barChangeErrors({ ...changeFormFromBar(BAR), name: "가".repeat(151) })).toEqual({ name: "매장명은 150자 이하여야 해요." });
    expect(barChangeErrors({ ...changeFormFromBar(BAR), place: PLACE, detail: "가".repeat(490) })).toEqual({
      address: "주소는 500자 이하여야 해요.",
    });
    expect(barChangeErrors(changeFormFromBar(BAR))).toEqual({});
  });

  it("puts a coordinate error under the address", () => {
    expect(["name", "address", "latitude", "longitude", ""].map(changeFieldOfPath)).toEqual([
      "name",
      "address",
      "address",
      "address",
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
  });
});
