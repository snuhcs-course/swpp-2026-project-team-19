import type { AddressResult } from "../application/kakaoAddress";
import type { BarChangeRequest, BarChangeRequestInput, BarDetail } from "../owner/queries";
import { characterCount, phoneError } from "./barInfo";

/**
 * Asking an operator to change the bar's name, address or phone (spec 3.20): the owner cannot change them with
 * PATCH /api/bars/{barId} (3.7, `CHANGE_REQUIRES_APPROVAL`). The app has no such screen yet (P51 and A8 add it to
 * the web first; the Android one is a follow-up), so this follows the spec, with the address found as in the
 * application's address step (src/application/barSteps.tsx `AddressStep`) and the phone checked as the app's bar
 * form checks it (OwnerBarEditRules.kt `barInfoError`, via src/bar/barInfo.ts `phoneError`).
 */
export const MAX_NAME = 150;
export const MAX_ADDRESS = 500;

export interface BarChangeForm {
  name: string;
  /** The address picked from the search, with its coordinates; null keeps the address. */
  place: AddressResult | null;
  /** Floor or unit, added after the picked address ("2층"). */
  detail: string;
  /** The phone as typed, starting as the bar's; empty asks to remove it. */
  phone: string;
}

export type BarChangeField = "name" | "address" | "phone";

type BarFields = Pick<BarDetail, "name" | "address" | "phone">;

export const changeFormFromBar = (bar: Pick<BarDetail, "name" | "phone">): BarChangeForm => ({
  name: bar.name,
  place: null,
  detail: "",
  phone: bar.phone ?? "",
});

/** The address to send: the picked one with the detail after it, or null when none was picked. */
export function fullAddress(form: BarChangeForm): string | null {
  if (!form.place) return null;
  return [form.place.address, form.detail].map((part) => part.trim()).filter(Boolean).join(" ");
}

/** The errors of the typed values, by field, with the server's limits (spec 3.20.2, 3.5). */
export function barChangeErrors(form: BarChangeForm, loaded: BarChangeForm): Partial<Record<BarChangeField, string>> {
  const errors: Partial<Record<BarChangeField, string>> = {};
  const name = form.name.trim();
  if (name === "") errors.name = "매장명을 입력해 주세요.";
  else if (characterCount(name) > MAX_NAME) errors.name = `매장명은 ${MAX_NAME}자 이하여야 해요.`;
  const address = fullAddress(form);
  if (address !== null && characterCount(address) > MAX_ADDRESS) errors.address = `주소는 ${MAX_ADDRESS}자 이하여야 해요.`;
  const phone = phoneError(form.phone, loaded.phone);
  if (phone) errors.phone = phone;
  return errors;
}

/** Whether the form differs from the bar as loaded, so leaving asks first. */
export function hasChangeEdits(bar: Pick<BarDetail, "name" | "phone">, form: BarChangeForm): boolean {
  return form.name !== bar.name || form.place !== null || form.detail !== "" || form.phone !== (bar.phone ?? "");
}

/**
 * The request body: the name when it differs, a picked address with its coordinates (spec 3.20.2 sends them
 * together), and the phone when it differs after trimming, null to remove it. Empty when nothing differs; the
 * server would answer NO_CHANGES.
 */
export function barChangeBody(bar: BarFields, form: BarChangeForm): BarChangeRequestInput {
  const body: BarChangeRequestInput = {};
  const name = form.name.trim();
  if (name !== bar.name) body.name = name;
  const address = fullAddress(form);
  if (form.place && address !== null) {
    body.address = address;
    body.latitude = form.place.latitude;
    body.longitude = form.place.longitude;
  }
  const phone = form.phone.trim() || null;
  if (phone !== bar.phone) body.phone = phone;
  return body;
}

/** Which form field a server `fieldErrors[].path` is about: the coordinates come from the picked address. */
export function changeFieldOfPath(path: string): BarChangeField | null {
  if (path === "name") return "name";
  if (path === "address" || path === "latitude" || path === "longitude") return "address";
  if (path === "phone") return "phone";
  return null;
}

/** The request in review, if any: the newest one while it is pending (spec 3.20.3). */
export const inReview = (items: readonly BarChangeRequest[]): BarChangeRequest | null =>
  items[0]?.status === "pending" ? items[0] : null;

/**
 * The newest request when an operator rejected it, to say why (3.20.7); a later request replaces it, and hiding it
 * (3.20.9) takes it and every older rejection out of the owner's list, so no older reason comes back.
 */
export const lastRejected = (items: readonly BarChangeRequest[]): BarChangeRequest | null =>
  items[0]?.status === "rejected" ? items[0] : null;

/** What a request asks for, one line each. A request may move the pin without a new address (3.20.2). */
export function requestedLines(request: Pick<BarChangeRequest, "requested">): string[] {
  const { name, address, latitude, phone, phoneRemoved } = request.requested;
  const lines: string[] = [];
  if (name !== null) lines.push(`매장명: ${name}`);
  if (address !== null) lines.push(`주소: ${address}`);
  else if (latitude !== null) lines.push("지도 위치 조정");
  if (phone !== null) lines.push(`전화번호: ${phone}`);
  else if (phoneRemoved) lines.push("전화번호 삭제");
  return lines;
}
