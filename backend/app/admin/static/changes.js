// Operator review of owners' bar change requests (API spec 3.20): the "정보 변경" tab of the dashboard. An owner's
// new name, address, location or phone takes effect only when an operator approves it here.
// Uses the helpers of app.js ($, el, api, withUsersRow, formatTime, fields, copyableId, showMessage, mapSearchLink,
// loadKakao, addressSearch, withoutUnit, resultLabel) and barBadge of bars.js.
// Data from the API is always put on the page as text (textContent), never as HTML.
"use strict";

const CHANGE_PAGE_SIZE = 20;
const CHANGE_DEFAULT_STATUS = "pending";
const CHANGE_STATUS_LABELS = { pending: "대기", approved: "승인됨", rejected: "반려됨", canceled: "취소됨" };
const CHANGE_FIELD_LABELS = { name: "업장명", address: "주소", location: "위치", phone: "전화번호" };
const NO_KAKAO_TEXT = "서버에 카카오 지도 설정(KAKAO_JAVASCRIPT_KEY)이 없어 지도를 보여 줄 수 없어요. 좌표와 카카오맵 링크로 확인하세요.";

const changes = {
  started: false,
  status: CHANGE_DEFAULT_STATUS,
  items: [],
  nextCursor: null,
  listRequest: 0,
  listLoading: false,
  selectedId: null,
  // The open request: the list item, or the action's answer once the list no longer holds it.
  detail: null,
  busy: false,
  notice: null,
  // Bumped on sign-out, so a response that arrives afterwards is dropped instead of shown.
  session: 0,
};

function changeBadge(status) {
  return el("span", { class: `badge ${status}` }, CHANGE_STATUS_LABELS[status] || status);
}

function changePath(changeRequestId, action) {
  return `/api/bar-change-requests/${encodeURIComponent(changeRequestId)}/${action}`;
}

function requestedFields(item) {
  const names = [];
  if (item.requested.name !== null) names.push("name");
  if (item.requested.address !== null) names.push("address");
  if (item.requested.latitude !== null) names.push("location");
  if (item.requested.phone !== null || item.requested.phoneRemoved) names.push("phone");
  return names;
}

function requesterText(requester) {
  return [requester.displayName, requester.email].filter(Boolean).join(" / ") || "-";
}

function coordinateText(latitude, longitude) {
  return `${latitude.toFixed(6)}, ${longitude.toFixed(6)}`;
}

// Great-circle distance in meters, enough to tell a pin correction from a move to another building.
function distanceMeters(from, to) {
  const radians = (degrees) => (degrees * Math.PI) / 180;
  const dLat = radians(to[0] - from[0]);
  const dLng = radians(to[1] - from[1]);
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(radians(from[0])) * Math.cos(radians(to[0])) * Math.sin(dLng / 2) ** 2;
  return 2 * 6371000 * Math.asin(Math.sqrt(a));
}

function distanceText(meters) {
  return meters < 1000 ? `${Math.round(meters)}m` : `${(meters / 1000).toFixed(1)}km`;
}

// Called by selectTab (checks.js) when the tab is opened.
function startChanges() {
  if (changes.started) return;
  changes.started = true;
  loadChanges(true);
}

// Requests hold owner emails, so nothing of them stays after sign-out (like clearDashboard).
function clearChanges() {
  changes.listRequest++;
  changes.session++;
  setChangesBusy(false);
  changes.started = false;
  changes.status = CHANGE_DEFAULT_STATUS;
  changes.items = [];
  changes.nextCursor = null;
  changes.listLoading = false;
  $("change-filters").elements.status.value = CHANGE_DEFAULT_STATUS;
  setChangeListStatus("");
  $("changes-load-more").hidden = true;
  closeChangeDetail();
}

// ---------- list (3.20.5) ----------

function setChangeListStatus(text, retry) {
  $("changes-status").textContent = text;
  $("changes-retry").hidden = !retry;
  $("changes-retry").onclick = retry || null;
}

async function loadChanges(reset) {
  if (reset) {
    changes.items = [];
    changes.nextCursor = null;
    renderChangeRows();
  }
  const request = ++changes.listRequest;
  changes.listLoading = true;
  $("changes-load-more").hidden = true;
  setChangeListStatus("불러오는 중...");
  const params = new URLSearchParams({ status: changes.status, limit: String(CHANGE_PAGE_SIZE) });
  if (changes.nextCursor) params.set("cursor", changes.nextCursor);
  try {
    const page = await api("GET", `/api/bar-change-requests?${params}`);
    if (request !== changes.listRequest) return;
    changes.listLoading = false;
    changes.items = changes.items.concat(page.items);
    changes.nextCursor = page.nextCursor;
    renderChangeRows();
    showChangeListSummary();
  } catch (error) {
    if (request !== changes.listRequest) return;
    changes.listLoading = false;
    if (error.status === 401) return;
    if (error.code === "FORBIDDEN") {
      showMessage("operator 권한이 없는 계정입니다.");
      return;
    }
    if (error.code === "VALIDATION_FAILED" && (changes.nextCursor || changes.status !== CHANGE_DEFAULT_STATUS)) {
      // A filter or cursor the server does not accept: start over from the defaults (3.20.5).
      changes.status = CHANGE_DEFAULT_STATUS;
      $("change-filters").elements.status.value = CHANGE_DEFAULT_STATUS;
      setChangeListStatus("조건을 처음으로 되돌렸어요.");
      loadChanges(true);
      return;
    }
    setChangeListStatus(error.message, () => loadChanges(false));
  }
}

function showChangeListSummary() {
  setChangeListStatus(
    changes.items.length
      ? `${changes.items.length}건${changes.nextCursor ? " (더 있음)" : ""}`
      : changes.nextCursor
        ? "이 페이지의 요청이 모두 처리되었어요."
        : changes.status === "pending"
          ? "검토할 변경 요청이 없어요."
          : "조건에 맞는 변경 요청이 없어요.",
  );
  $("changes-load-more").hidden = !changes.nextCursor;
}

function renderChangeRows() {
  const rows = changes.items.map((item) =>
    el(
      "tr",
      {
        tabindex: "0",
        class: item.changeRequestId === changes.selectedId ? "selected" : null,
        onclick: () => selectChange(item.changeRequestId),
        onkeydown: (event) => {
          if (event.key === "Enter") selectChange(item.changeRequestId);
        },
      },
      el("td", {}, formatTime(item.createdAt)),
      el("td", { class: "wrap" }, item.current.name),
      el("td", {}, requestedFields(item).map((name) => CHANGE_FIELD_LABELS[name]).join(", ")),
      el("td", { class: "wrap" }, requesterText(item.requestedBy)),
      el("td", {}, changeBadge(item.status)),
    ),
  );
  $("change-rows").replaceChildren(...rows);
}

// Puts the request's new state in the list, or drops it once it no longer matches the status filter. The
// cursor is keyed on the last row the server returned, so dropping rows here skips nothing on the next page.
function replaceChangeItem(item) {
  const index = changes.items.findIndex((other) => other.changeRequestId === item.changeRequestId);
  if (index < 0) return;
  if (changes.status === "all" || item.status === changes.status) changes.items[index] = item;
  else changes.items.splice(index, 1);
  renderChangeRows();
  // A load in flight shows its own status when it finishes.
  if (!changes.listLoading) showChangeListSummary();
}

// ---------- detail ----------

// The list item is the whole request (3.20.1), so the detail needs no request of its own; a stale one is read
// again from the bar's requests (3.20.3) when an action finds it already handled. Another request cannot be
// opened while an action runs, so its result never lands on the wrong one.
function selectChange(changeRequestId) {
  if (changes.busy) return;
  changes.selectedId = changeRequestId;
  changes.detail = null;
  changes.notice = null;
  renderChangeRows();
  renderChangeDetail();
}

function selectedChange() {
  if (changes.detail && changes.detail.changeRequestId === changes.selectedId) return changes.detail;
  return changes.items.find((item) => item.changeRequestId === changes.selectedId) || null;
}

function closeChangeDetail(message) {
  changes.selectedId = null;
  changes.detail = null;
  changes.notice = null;
  renderChangeRows();
  $("change-detail").replaceChildren(el("p", { class: "placeholder" }, message || "목록에서 변경 요청을 고르세요."));
}

function unchanged() {
  return el("span", { class: "placeholder" }, "그대로");
}

function compareTable(item) {
  const { current, requested } = item;
  const row = (name, now, asked) =>
    el("tr", {}, el("th", {}, CHANGE_FIELD_LABELS[name]), el("td", {}, now), el("td", { class: "requested" }, asked ?? unchanged()));
  return el(
    "table",
    { class: "compare" },
    el("thead", {}, el("tr", {}, el("th", {}), el("th", {}, "지금"), el("th", {}, "요청"))),
    el(
      "tbody",
      {},
      row("name", current.name, requested.name),
      row("address", current.address, requested.address),
      row(
        "location",
        coordinateText(current.latitude, current.longitude),
        requested.latitude === null ? null : coordinateText(requested.latitude, requested.longitude),
      ),
      // A removal is asked for explicitly (phoneRemoved); a null phone alone is no request.
      row(
        "phone",
        current.phone ?? el("span", { class: "placeholder" }, "없음"),
        requested.phoneRemoved ? el("span", { class: "removed" }, "번호 삭제") : requested.phone,
      ),
    ),
  );
}

function renderChangeDetail() {
  const item = selectedChange();
  if (!item) return;
  changes.detail = item;
  const { current, requested } = item;
  const pending = item.status === "pending";
  const children = [
    el("h2", {}, current.name),
    el("div", { class: "action-row" }, changeBadge(item.status), current.status !== "active" ? barBadge(current.status) : null),
  ];
  if (changes.notice) children.push(el("p", { class: `notice ${changes.notice.kind}`, role: "status" }, changes.notice.text));

  children.push(el("h3", {}, "바꿀 내용"));
  children.push(compareTable(item));
  children.push(
    el(
      "p",
      { class: "hint" },
      item.status === "approved"
        ? "승인해서 반영된 요청이에요. \"지금\"은 반영된 뒤의 값이에요."
        : "\"지금\"은 목록을 불러온 때의 업장 값이에요. 요청에 없는 항목은 바뀌지 않아요.",
    ),
  );
  if (requested.address !== null) children.push(el("p", {}, mapSearchLink(requested.address)));
  // Once handled, the bar no longer shows where it was, so there is nothing left to compare on the map.
  if (requested.latitude !== null && pending) children.push(locationCheck(item));

  children.push(el("h3", {}, "요청"));
  const rows = [
    ["요청 ID", copyableId(item.changeRequestId)],
    ["업장 ID", copyableId(item.barId)],
    ["요청한 업주", requesterText(item.requestedBy)],
    ["사용자 ID", copyableId(item.requestedBy.userId)],
    ["요청 시각", formatTime(item.createdAt)],
  ];
  if (item.reviewedAt) rows.push([item.status === "approved" ? "승인 시각" : "반려 시각", formatTime(item.reviewedAt)]);
  if (item.canceledAt) rows.push(["취소 시각", formatTime(item.canceledAt)]);
  if (item.rejectionReason) rows.push(["반려 사유", item.rejectionReason]);
  // The owner hid it from their screens (3.20.9); it stays here for the record.
  if (item.dismissedAt) rows.push(["업주가 숨긴 시각", formatTime(item.dismissedAt)]);
  children.push(fields(rows));
  if (item.status === "canceled") {
    children.push(el("p", { class: "hint" }, "업주가 취소했거나, 업주가 해제되거나 매장이 폐업해 함께 취소된 요청이에요."));
  }
  if (item.requested.phoneRemoved) {
    children.push(
      el("p", { class: "hint" }, "번호를 지우면 업주가 공개에 동의한 연락처가 있을 때 그 연락처가 손님에게 대신 보여요."),
    );
  }

  if (pending) {
    children.push(el("h3", {}, "처리"));
    children.push(
      el(
        "div",
        { class: "action-row" },
        el("button", { type: "button", onclick: () => approveChange(item) }, "승인하고 업장에 반영"),
      ),
    );
    children.push(changeRejectForm(item));
  }
  $("change-detail").replaceChildren(...children);
}

// ---------- location check (Kakao map) ----------

// The map shows where the bar is now and where the owner asks to move it, so a pin correction can be told
// from a move to another place. The address search finds where the requested address is, to compare it with
// the requested pin. Both run in the browser (app.js); the API is not involved.
function locationCheck(item) {
  const { current, requested } = item;
  const now = [current.latitude, current.longitude];
  const asked = [requested.latitude, requested.longitude];
  const status = el("p", { class: "hint", "data-role": "map-status" }, "지도를 불러오는 중...");
  const container = el("div", { class: "map", hidden: true });
  const geocodeStatus = el("p", { class: "hint" });
  const address = requested.address || current.address;
  const geocodeButton = el(
    "button",
    {
      type: "button",
      class: "secondary",
      disabled: !config.kakaoJavascriptKey,
      onclick: () => checkAddress(item, view, geocodeButton, geocodeStatus),
    },
    requested.address ? "요청한 주소로 위치 찾기" : "지금 주소로 위치 찾기",
  );
  const view = { map: null, kakao: null, address };
  const box = el(
    "div",
    { class: "map-box" },
    el("p", {}, `지금 위치에서 ${distanceText(distanceMeters(now, asked))} 떨어진 곳이에요.`),
    container,
    status,
    el("div", { class: "action-row" }, geocodeButton),
    geocodeStatus,
  );
  showLocations(item, view, container, status);
  return box;
}

async function showLocations(item, view, container, status) {
  let kakao;
  try {
    if (!config.kakaoJavascriptKey) throw new Error(NO_KAKAO_TEXT);
    kakao = await loadKakao();
  } catch (error) {
    status.textContent = error.message;
    status.classList.add("error-text");
    return;
  }
  // The detail may have been replaced while the SDK loaded.
  if (!container.isConnected) return;
  container.hidden = false;
  const { current, requested } = item;
  const now = new kakao.maps.LatLng(current.latitude, current.longitude);
  const asked = new kakao.maps.LatLng(requested.latitude, requested.longitude);
  const map = new kakao.maps.Map(container, { center: asked, level: 3 });
  view.map = map;
  view.kakao = kakao;
  pinLabel(kakao, map, now, "지금", "now");
  pinLabel(kakao, map, asked, "요청", "asked");
  const bounds = new kakao.maps.LatLngBounds();
  bounds.extend(now);
  bounds.extend(asked);
  map.setBounds(bounds);
  status.textContent = "\"지금\"은 업장의 현재 위치, \"요청\"은 업주가 요청한 위치예요.";
}

function pinLabel(kakao, map, position, text, kind) {
  new kakao.maps.Marker({ map, position, title: text });
  new kakao.maps.CustomOverlay({
    map,
    position,
    yAnchor: 2.6,
    content: el("span", { class: `map-label ${kind}` }, text),
  });
}

async function checkAddress(item, view, button, status) {
  button.disabled = true;
  status.classList.remove("error-text");
  status.textContent = "찾는 중...";
  try {
    const kakao = await loadKakao();
    let results = await addressSearch(kakao, view.address);
    const shorter = withoutUnit(view.address);
    if (!results.length && shorter !== view.address) results = await addressSearch(kakao, shorter);
    if (!status.isConnected) return;
    if (!results.length) {
      status.textContent = "주소로 위치를 찾지 못했어요. 카카오맵에서 직접 확인하세요.";
      status.classList.add("error-text");
      return;
    }
    // Kakao gives x as the longitude and y as the latitude.
    const found = [Number(results[0].y), Number(results[0].x)];
    const gap = distanceMeters(found, [item.requested.latitude, item.requested.longitude]);
    status.textContent = `${resultLabel(results[0])}: 요청한 위치와 ${distanceText(gap)} 차이${
      results.length > 1 ? ` (검색 결과 ${results.length}곳 중 첫 번째)` : ""
    }`;
    if (view.map) pinLabel(kakao, view.map, new kakao.maps.LatLng(...found), "주소", "found");
  } catch (error) {
    if (!status.isConnected) return;
    status.textContent = error.message;
    status.classList.add("error-text");
  } finally {
    button.disabled = changes.busy || !config.kakaoJavascriptKey;
  }
}

// ---------- actions (3.20.6, 3.20.7) ----------

function changeRejectForm(item) {
  const reason = el("textarea", { name: "reason", maxlength: "500", placeholder: "업주에게 그대로 보입니다." });
  const error = el("div", { class: "message error", hidden: true });
  const form = el(
    "form",
    { class: "actions", novalidate: true },
    el("label", {}, "반려 사유"),
    reason,
    error,
    el("div", { class: "action-row" }, el("button", { type: "submit", class: "danger" }, "반려")),
  );
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    const text = reason.value.trim();
    error.hidden = Boolean(text) && text.length <= 500;
    error.textContent = text ? "500자 이하로 입력하세요." : "반려 사유를 입력하세요.";
    if (error.hidden) rejectChange(item, text);
  });
  return form;
}

function setChangesBusy(busy) {
  changes.busy = busy;
  $("change-rows").classList.toggle("busy", busy);
  for (const control of $("change-filters").elements) control.disabled = busy;
  $("changes-load-more").disabled = busy;
  $("changes-retry").disabled = busy;
  for (const button of $("change-detail").querySelectorAll("button")) button.disabled = busy;
}

// Runs one action on the open request with the controls disabled, then shows the result on it.
async function runChangeAction(item, call, successText) {
  if (changes.busy) return;
  const session = changes.session;
  setChangesBusy(true);
  const stillOpen = () => session === changes.session && changes.selectedId === item.changeRequestId;
  try {
    // Approving and rejecting record the operator, who needs a users row (3.20.6).
    const updated = await withUsersRow(call);
    if (session !== changes.session) return;
    // A list request still in flight may have read the request before this change; load again.
    if (changes.listLoading) loadChanges(true);
    else replaceChangeItem(updated);
    if (!stillOpen()) return;
    changes.detail = updated;
    changes.notice = { kind: "ok", text: successText };
    renderChangeDetail();
  } catch (error) {
    if (error.status === 401 || !stillOpen()) return;
    handleChangeActionError(item, error);
  } finally {
    if (session === changes.session) setChangesBusy(false);
  }
}

function approveChange(item) {
  const asked = requestedFields(item).map((name) => CHANGE_FIELD_LABELS[name]).join(", ");
  const lines = [`${item.current.name}의 ${asked} 변경을 승인할까요?`, "", "승인하면 바로 고객 검색과 지도에 반영돼요."];
  if (item.requested.address !== null) lines.push("", "새 주소와 지도 위치가 맞는지 먼저 확인하세요.");
  if (!window.confirm(lines.join("\n"))) return;
  runChangeAction(item, () => api("POST", changePath(item.changeRequestId, "approve")), "승인했어요. 업장에 반영됐어요.");
}

function rejectChange(item, reason) {
  if (!window.confirm(`${item.current.name}의 변경 요청을 반려할까요? 업장은 바뀌지 않아요.`)) return;
  runChangeAction(item, () => api("POST", changePath(item.changeRequestId, "reject"), { reason }), "반려했어요.");
}

function handleChangeActionError(item, error) {
  switch (error.code) {
    case "INVALID_CHANGE_REQUEST_STATE":
      refreshChange(item, "이미 처리된 요청이에요. 업주가 취소했거나 업주가 해제되었을 수 있어요. 최신 상태를 불러왔어요.");
      return;
    case "BAR_CHANGE_REQUEST_NOT_FOUND":
      closeChangeDetail("변경 요청을 찾을 수 없어요. 목록을 다시 불러옵니다.");
      loadChanges(true);
      return;
    case "FORBIDDEN":
      showMessage("operator 권한이 없는 계정입니다.");
      return;
    case "VALIDATION_FAILED":
      changes.notice = { kind: "error", text: error.fieldErrors.map((e) => e.message).join(" ") || error.message };
      renderChangeDetail();
      return;
    default:
      changes.notice = { kind: "error", text: error.message };
      renderChangeDetail();
  }
}

// Reads the request again from the bar's requests (3.20.3); an operator gets all of them.
async function refreshChange(item, text) {
  const session = changes.session;
  try {
    const { items } = await api("GET", `/api/bars/${encodeURIComponent(item.barId)}/change-requests`);
    if (session !== changes.session) return;
    const fresh = items.find((other) => other.changeRequestId === item.changeRequestId);
    if (!fresh) {
      closeChangeDetail("변경 요청을 찾을 수 없어요. 목록을 다시 불러옵니다.");
      loadChanges(true);
      return;
    }
    if (changes.listLoading) loadChanges(true);
    else replaceChangeItem(fresh);
    if (changes.selectedId !== item.changeRequestId) return;
    changes.detail = fresh;
    changes.notice = { kind: "warn", text };
  } catch (error) {
    if (error.status === 401 || session !== changes.session) return;
    changes.notice = { kind: "error", text: `${text} 다시 불러오지 못했어요: ${error.message}` };
  }
  if (changes.selectedId === item.changeRequestId) renderChangeDetail();
}

// ---------- wiring ----------

$("change-filters").addEventListener("change", (event) => {
  if (event.target.name !== "status") return;
  changes.status = event.target.value;
  closeChangeDetail();
  loadChanges(true);
});
$("changes-refresh").addEventListener("click", () => loadChanges(true));
$("changes-load-more").addEventListener("click", () => loadChanges(false));
