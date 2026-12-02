import type { components } from "../api/schema";
import { formatOwnerPhone } from "../application/rules";
import { draftFromHours, hoursInput, sameHours, weeklyHoursError, type DayDraft } from "./weeklyHours";

/**
 * Editing a bar's description, default pour and tags (spec 3.7), ported from the Android app:
 * - android/.../ui/owner/OwnerBarEditRules.kt: `barInfoError`, `withBarInfo`, `toggleBarTag`, `canCreateOwnerTagDraft`.
 * - android/.../ui/owner/OwnerInfoHtmlV4Screen.kt: the form, its tag suggestions and when it counts as edited.
 * - android/.../data/owner/LiveOwnerScreenRepository.kt `persistBar`: only changed fields are sent.
 *
 * Name, address and phone are not edited here: the owner asks an operator to change them (spec 3.20,
 * src/bar/barChange.ts), and PATCH refuses an owner's different phone (3.7, `CHANGE_REQUIRES_APPROVAL`). The app's
 * form still edits the phone directly; the web follows the spec here until the app does too.
 * The regular hours (spec 3.15.1) are in the same form and the same PATCH, as in the app (src/bar/weeklyHours.ts).
 */
export type BarDetail = components["schemas"]["BarDetail"];
export type BarUpdate = components["schemas"]["BarUpdateInput"];

/** What the form holds, as typed. */
export interface BarInfoForm {
  description: string;
  /** Digits only; empty for none. */
  pourMl: string;
  tags: string[];
  /** The weekdays set; one left out has no information. */
  hours: DayDraft[];
  /**
   * The owner's consent to show their contact phone while the bar has no phone (spec 3.6 and 3.7
   * `ownerContactPhonePublic`); null when the bar has no owner, and then not shown or sent.
   */
  contactPhonePublic: boolean | null;
}

export type BarInfoField = "description" | "defaultPourMl" | "tags" | "weeklyHours" | "ownerContactPhonePublic";

export const MAX_DESCRIPTION = 100;
export const MAX_PHONE = 30;
export const MAX_TAGS = 5;
export const MAX_TAG_LENGTH = 24;

/**
 * The phone customers see now (spec 3.6 `customerPhone`), said under the bar's phone. It is the saved state, not a
 * requested phone, which changes nothing until approved. The app has no such line yet; this is the wording for it.
 */
export function customerPhoneHint(bar: Pick<BarDetail, "customerPhone" | "customerPhoneSource">): string {
  switch (bar.customerPhoneSource) {
    case "owner_contact":
      return `매장 번호가 없어서 손님에게는 사장님 연락처(${formatOwnerPhone(bar.customerPhone ?? "")})가 보여요. 매장 번호가 생기면 매장 번호가 대신 보여요.`;
    case "bar":
      return "손님에게 이 번호가 보여요.";
    default:
      return "손님에게 보이는 번호가 없어요.";
  }
}

/** Characters as the server counts them (Python), so an emoji is one, not two UTF-16 units. */
export const characterCount = (value: string): number => [...value].length;

export function formFromBar(
  bar: Pick<BarDetail, "description" | "defaultPourMl" | "tags" | "weeklyHours" | "ownerContactPhonePublic">,
): BarInfoForm {
  return {
    description: bar.description ?? "",
    pourMl: bar.defaultPourMl?.toString() ?? "",
    tags: [...bar.tags],
    hours: draftFromHours(bar.weeklyHours),
    contactPhonePublic: bar.ownerContactPhonePublic,
  };
}

/** OwnerBarEditRules.kt `barInfoError`: the phone accepts digits and phone symbols only, as in the app. */
export const PHONE_PATTERN = /^[+0-9() .-]{1,30}$/;

/**
 * The error of a typed phone, checked only once the owner edits it (`loaded` is the phone as opened): the API takes
 * any text up to 30 characters, and an operator may have saved one the app's rule refuses (e.g. "02-123 내선 4").
 * Left as it is, such a phone must not keep the owner from sending the rest. Empty is fine: it removes the phone.
 */
export function phoneError(phone: string, loaded: string): string | undefined {
  if (phone === loaded) return undefined;
  if (phone.length > MAX_PHONE || (phone.trim() !== "" && !PHONE_PATTERN.test(phone))) {
    return "전화번호는 숫자와 전화번호 기호만 입력해 주세요.";
  }
  return undefined;
}

/**
 * The errors of the typed values, by field (OwnerBarEditRules.kt `barInfoError`, same messages). The
 * description is counted after trimming, as the server does (spec 3.7).
 */
export function barInfoErrors(form: BarInfoForm): Partial<Record<BarInfoField, string>> {
  const errors: Partial<Record<BarInfoField, string>> = {};
  if (characterCount(form.description.trim()) > MAX_DESCRIPTION) errors.description = "한 줄 소개는 100자 이하여야 해요.";
  if (form.pourMl !== "") {
    const pour = Number(form.pourMl);
    if (!/^\d+$/.test(form.pourMl) || pour < 1 || pour > 999) errors.defaultPourMl = "기본 잔 용량은 1~999ml 사이로 입력해 주세요.";
  }
  const hours = weeklyHoursError(form.hours);
  if (hours) errors.weeklyHours = hours;
  return errors;
}

const sameTags = (a: readonly string[], b: readonly string[]) => a.length === b.length && a.every((tag, index) => tag === b[index]);

/** Whether the form differs from the bar as loaded (OwnerInfoHtmlV4Screen.kt `hasEdits`: the values as typed). */
export function hasEdits(bar: BarDetail, form: BarInfoForm): boolean {
  const loaded = formFromBar(bar);
  return (
    form.description !== loaded.description ||
    form.pourMl !== loaded.pourMl ||
    !sameTags(form.tags, loaded.tags) ||
    !sameHours(form.hours, loaded.hours) ||
    form.contactPhonePublic !== loaded.contactPhonePublic
  );
}

/**
 * The PATCH body (spec 3.7): only the fields that change (LiveOwnerScreenRepository.kt `persistBar`), each
 * normalized as `withBarInfo` does. A blank description is sent as null, which removes it. The tags
 * are sent whole, since the server replaces them all. An empty body means there is nothing to send.
 */
export function barUpdate(bar: BarDetail, form: BarInfoForm): BarUpdate {
  const body: BarUpdate = {};
  const description = form.description.trim() || null;
  if (description !== bar.description) body.description = description;
  const pour = form.pourMl === "" ? null : Number(form.pourMl);
  if (pour !== bar.defaultPourMl) body.defaultPourMl = pour;
  if (!sameTags(form.tags, bar.tags)) body.tags = [...form.tags];
  // The whole list, since the server replaces it (spec 3.7); only when what would be sent changed.
  if (!sameHours(form.hours, draftFromHours(bar.weeklyHours))) body.weeklyHours = hoursInput(form.hours);
  if (form.contactPhonePublic !== null && form.contactPhonePublic !== bar.ownerContactPhonePublic) {
    body.ownerContactPhonePublic = form.contactPhonePublic;
  }
  return body;
}

const sameTag = (a: string, b: string) => a.toLowerCase() === b.toLowerCase();

/**
 * Adds a tag, or removes it when one equal ignoring case is selected (OwnerBarEditRules.kt `toggleBarTag`).
 * Null when the tag is blank or too long, or when a sixth would be added.
 */
export function toggleTag(current: readonly string[], candidate: string): string[] | null {
  const value = candidate.trim();
  if (value === "" || characterCount(value) > MAX_TAG_LENGTH) return null;
  const existing = current.findIndex((tag) => sameTag(tag, value));
  if (existing >= 0) return current.filter((_, index) => index !== existing);
  if (current.length >= MAX_TAGS) return null;
  return [...current, value];
}

/** Whether the typed tag is a new one to offer (OwnerBarEditRules.kt `canCreateOwnerTagDraft`). */
export function canCreateTag(query: string, available: readonly string[], selected: readonly string[]): boolean {
  const candidate = query.trim();
  return candidate !== "" && ![...available, ...selected].some((tag) => sameTag(tag, candidate));
}

/**
 * Suggested tags (OwnerInfoHtmlV4Screen.kt `OWNER_HTML_V4_TAGS`): the app's design suggestions, not a server
 * list. The spec has no tag vocabulary (3.7), so any tag can also be typed.
 */
export const SUGGESTED_TAGS = ["위스키 전문", "칵테일", "혼술바", "조용한 분위기", "안주", "클래식 인테리어", "데이트", "바 좌석", "단체석"];

/**
 * The tags to offer for `query` (OwnerInfoHtmlV4Screen.kt `candidates`): the suggestions and the tags of the
 * owner's bars, each once ignoring case, without the selected ones, matching the query, at most seven.
 */
export function tagCandidates(query: string, selected: readonly string[], ownBarTags: readonly string[]): string[] {
  const seen = new Set<string>();
  const needle = query.trim().toLowerCase();
  return [...SUGGESTED_TAGS, ...ownBarTags]
    .filter((tag) => {
      const key = tag.toLowerCase();
      if (seen.has(key)) return false;
      seen.add(key);
      return true;
    })
    .filter((tag) => !selected.some((chosen) => sameTag(chosen, tag)))
    .filter((tag) => tag.toLowerCase().includes(needle))
    .slice(0, 7);
}

/** The pool `canCreateTag` checks against (OwnerInfoHtmlV4Screen.kt `canCreate`). */
export const availableTags = (ownBarTags: readonly string[]): string[] => [...SUGGESTED_TAGS, ...ownBarTags];

/** Which form field a server `fieldErrors[].path` belongs to (`tags[2]` is the tags field). */
export function fieldOfPath(path: string): BarInfoField | null {
  if (path === "description" || path === "defaultPourMl" || path === "ownerContactPhonePublic") return path;
  if (path === "tags" || path.startsWith("tags[")) return "tags";
  if (path === "weeklyHours" || path.startsWith("weeklyHours[")) return "weeklyHours";
  return null;
}

/**
 * The weekday a `weeklyHours[i]...` error is about: `i` is the place in the list that was sent, which is in
 * weekday order (`hoursInput`). Null for an error about the whole list.
 */
export function dayOfHoursPath(path: string, sent: readonly { dayOfWeek: number }[]): number | null {
  const match = /^weeklyHours\[(\d+)\]/.exec(path);
  return match ? (sent[Number(match[1])]?.dayOfWeek ?? null) : null;
}
