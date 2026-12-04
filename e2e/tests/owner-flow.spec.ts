import { apiGet, expect, test } from "../support/fixtures";
import { barPhoto, menuBoardPhoto } from "../support/images";

// A made-up business: the number only has to pass the check digit (owner-web/src/application/rules.ts); the
// API's NTS check is faked to match it (e2e/backend/serve.py).
const BUSINESS = { number: "1234567891", representative: "김테스트", openingDate: "20200102" };
const BAR = { name: "E2E 테스트 바", address: "서울특별시 관악구 관악로 1", detail: "2층", phone: "0212345678" };
const CONTACT_PHONE = "01012345678";
const INTRO = "E2E로 만든 조용한 위스키 바";

/** The public menu of spec 3.9 (GET /api/bars/{barId}/menu), as much of it as the test reads. */
interface PublicMenu {
  name: string;
  address: string;
  description: string | null;
  weeklyHours: { dayOfWeek: number; closed: boolean; openTime: string | null; closeTime: string | null }[];
  photos: { photoId: string }[];
  menuVersion: number | null;
  items: {
    displayName: string;
    productName: string | null;
    soldOut: boolean;
    options: { pourMl: number | null; priceKrw: number }[];
  }[];
}

test("an owner applies, an operator approves, and the owner sets up and publishes the menu", async ({ owner, operator }) => {
  const page = owner.page;
  let barHome = "";
  let barId = "";
  const publicMenu = () => apiGet<PublicMenu>(`/api/bars/${barId}/menu`); // as a guest: no token

  await test.step("owner signs in with Google", async () => {
    await page.goto("/owner/");
    await page.getByRole("button", { name: "Google로 로그인" }).click();
    // A new account with no application and no bar starts the application.
    await expect(page.getByRole("heading", { name: /매장 등록은/ })).toBeVisible();
  });

  await test.step("owner applies for a new bar", async () => {
    const next = page.getByRole("button", { name: "다음" });
    await page.getByRole("button", { name: "시작하기" }).click();
    // The certificate photo would go to CLOVA OCR, which the E2E server does not have: type the values instead.
    await page.getByRole("button", { name: /직접 입력하기/ }).click();
    await page.getByLabel("사업자등록번호").fill(BUSINESS.number);
    await next.click();
    await page.getByLabel("대표자 성명").fill(BUSINESS.representative);
    await next.click();
    await page.getByLabel("개업일").fill(BUSINESS.openingDate);
    await next.click();
    await page.getByRole("button", { name: "확인하기" }).click();
    await expect(page.getByRole("heading", { name: /사업자 정보가\s*확인됐어요/ })).toBeVisible();
    await next.click();

    await page.getByLabel("매장 이름").fill(BAR.name);
    await expect(next).toBeEnabled(); // no registered bar has this name
    await next.click();
    await page.getByLabel("대표 사진").setInputFiles(barPhoto(1));
    await next.click();
    // Without a Kakao key the address search is off and the address is typed.
    await page.getByLabel("주소", { exact: true }).fill(BAR.address);
    await page.getByLabel("상세 주소").fill(BAR.detail);
    await next.click();
    await page.getByLabel("매장 전화번호").fill(BAR.phone);
    await next.click();
    await page.getByLabel("메뉴판 사진 추가").setInputFiles(menuBoardPhoto());
    await expect(page.getByRole("button", { name: "1번째 사진 빼기" })).toBeVisible();
    await next.click();
    await page.getByLabel("연락받을 번호").fill(CONTACT_PHONE);
    await next.click();

    await expect(page.getByRole("heading", { name: /이렇게\s*신청할게요/ })).toBeVisible();
    await page.getByRole("button", { name: "신청하기" }).click();
    await expect(page.getByRole("heading", { name: "신청을 마쳤어요" })).toBeVisible();
    await page.getByRole("button", { name: "확인" }).click();
    await expect(page.getByRole("article", { name: BAR.name })).toContainText("검토 중");
  });

  await test.step("operator approves the application in /admin", async () => {
    const admin = operator.page;
    await admin.goto("/admin/");
    await admin.getByRole("button", { name: "Google로 로그인" }).click();
    await admin.getByRole("row").filter({ hasText: BAR.name }).click();
    const detail = admin.locator("#detail");
    await expect(detail).toContainText(BAR.name);
    // The form starts from what the owner proposed; without a Kakao key the coordinates are typed.
    const form = detail.locator("form").filter({ has: admin.getByRole("button", { name: "확인한 정보로 승인" }) });
    await expect(form.locator("input[name=name]")).toHaveValue(BAR.name);
    await form.locator("input[name=latitude]").fill("37.478100");
    await form.locator("input[name=longitude]").fill("126.951500");
    admin.once("dialog", (dialog) => void dialog.accept());
    await form.getByRole("button", { name: "확인한 정보로 승인" }).click();
    await expect(detail).toContainText("승인했습니다");
  });

  await test.step("owner opens the approved bar", async () => {
    await page.goto("/owner/");
    const card = page.getByRole("article", { name: BAR.name });
    // Approval started the first menu import from the application's menu photo.
    await expect(card).toContainText("메뉴 확인 필요");
    await card.getByRole("link", { name: "매장 관리하기" }).click();
    await expect(page.getByRole("heading", { name: "매장 정보 관리" })).toBeVisible();
    barHome = page.url();
    barId = new URL(barHome).pathname.split("/").pop() ?? "";

    const before = await publicMenu();
    expect(before.name).toBe(BAR.name);
    expect(before.items).toEqual([]);
  });

  await test.step("owner edits the bar's info and regular hours", async () => {
    await page.getByRole("link", { name: /매장 정보 관리/ }).click();
    await page.getByLabel("한 줄 소개").fill(INTRO);
    await page.getByLabel("매장 기본 잔 용량 (ml)").fill("30");
    // Monday 19:00 to 02:00 (the next day), copied to the other weekdays; Sunday closed; Saturday left empty.
    await page.getByLabel("월요일 시작 시").selectOption({ label: "19시" });
    await page.getByLabel("월요일 시작 분").selectOption({ label: "00분" });
    await page.getByLabel("월요일 종료 시").selectOption({ label: "02시" });
    await page.getByLabel("월요일 종료 분").selectOption({ label: "00분" });
    await page.getByRole("button", { name: "평일에 복사" }).click();
    await expect(page.getByLabel("금요일 종료 시")).toHaveValue(await page.getByLabel("월요일 종료 시").inputValue());
    await page.getByRole("listitem", { name: "일요일" }).getByLabel("휴무").check();
    await page.getByRole("button", { name: "저장하기" }).click();
    await expect(page).toHaveURL(barHome);
  });

  await test.step("owner adds a second bar photo", async () => {
    await page.goto(`${barHome}/photos`);
    await expect(page.getByText("1/15장")).toBeVisible();
    await page.locator("input[type=file]").setInputFiles(barPhoto(2));
    await expect(page.getByText("2/15장")).toBeVisible();
    await expect(page.getByRole("list", { name: "매장 사진" }).getByRole("listitem", { name: "사진 2" })).toBeVisible();
  });

  await test.step("owner reviews the AI reading of the menu photo", async () => {
    await page.goto(barHome);
    await page.getByRole("link", { name: /메뉴판 확인 준비 완료/ }).click();
    await expect(page.getByText("검수 0/2 완료")).toBeVisible();

    // Two lines read as the same whisky were merged; the owner picks which 30 ml price is right.
    const glenfiddich = page.getByRole("listitem", { name: "글렌피딕 12년" });
    await expect(glenfiddich).toContainText("연결된 위스키: Glenfiddich 12");
    await glenfiddich.getByRole("radio", { name: "사진 17,000원" }).check();
    // A whisky the catalogue does not have is published under its own name, for an operator to link later.
    const unknown = page.getByRole("listitem", { name: "Unknown Distillery 25" });
    await unknown.getByRole("button", { name: "이 이름으로 등록" }).click();
    await expect(page.getByText("검수 2/2 완료")).toBeVisible();
  });

  await test.step("owner publishes the reviewed menu", async () => {
    await page.getByRole("button", { name: "게시하기" }).click();
    const confirm = page.getByRole("dialog", { name: "이대로 게시할까요?" });
    await expect(confirm).toContainText("연결 없이 등록할 메뉴 1건");
    await confirm.getByRole("button", { name: "게시하기" }).click();
    await expect(page.getByRole("heading", { name: "메뉴를 게시했어요." })).toBeVisible();
    await expect(page.getByText("메뉴에 2개를 더했어요.")).toBeVisible();
  });

  let publishedVersion = 0;
  await test.step("the public menu API shows the bar and its published menu", async () => {
    const menu = await publicMenu();
    publishedVersion = menu.menuVersion ?? 0;
    expect(publishedVersion).toBeGreaterThan(0);
    expect(menu.address).toBe(`${BAR.address} ${BAR.detail}`);
    expect(menu.description).toBe(INTRO);
    expect(menu.photos).toHaveLength(2);
    expect(menu.weeklyHours).toContainEqual({ dayOfWeek: 1, closed: false, openTime: "19:00", closeTime: "02:00" });
    expect(menu.weeklyHours).toContainEqual({ dayOfWeek: 5, closed: false, openTime: "19:00", closeTime: "02:00" });
    expect(menu.weeklyHours).toContainEqual({ dayOfWeek: 7, closed: true, openTime: null, closeTime: null });
    expect(menu.weeklyHours.find((day) => day.dayOfWeek === 6)).toBeUndefined();

    expect(menu.items.map((item) => item.displayName)).toEqual(["글렌피딕 12년", "Unknown Distillery 25"]);
    const [glenfiddich, unknown] = menu.items;
    expect(glenfiddich.productName).toBe("Glenfiddich 12");
    expect(glenfiddich.options.map(({ pourMl, priceKrw }) => ({ pourMl, priceKrw }))).toEqual([
      { pourMl: 15, priceKrw: 9000 },
      { pourMl: 30, priceKrw: 17000 },
    ]);
    expect(unknown.productName).toBeNull();
    expect(unknown.options.map(({ pourMl, priceKrw }) => ({ pourMl, priceKrw }))).toEqual([{ pourMl: 30, priceKrw: 45000 }]);
  });

  await test.step("owner edits a published menu item and marks another sold out", async () => {
    await page.getByRole("link", { name: "메뉴 관리로 돌아가기" }).click();
    await expect(page.getByText("전체 2개")).toBeVisible();
    await page.getByRole("link", { name: "글렌피딕 12년 수정" }).click();
    await expect(page.getByRole("heading", { name: "메뉴 수정" })).toBeVisible();
    await page.getByRole("group", { name: "2번 옵션" }).getByLabel("가격 (원)").fill("18000");
    await page.getByRole("button", { name: "저장하기" }).click();

    const item = page.getByRole("link", { name: "글렌피딕 12년 수정" });
    await expect(item).toContainText("18,000원");
    await page.getByRole("button", { name: "Unknown Distillery 25 품절 처리" }).click();
    await page.getByRole("dialog", { name: "품절 처리할까요?" }).getByRole("button", { name: "상태 변경" }).click();
    await expect(page.getByRole("link", { name: "Unknown Distillery 25 수정" })).toContainText("품절");
  });

  await test.step("the public menu API shows the edits", async () => {
    // A guest's menu leaves sold-out items out (spec 3.9).
    await expect
      .poll(async () => {
        const menu = await publicMenu();
        return menu.items.map((entry) => ({
          name: entry.displayName,
          soldOut: entry.soldOut,
          prices: entry.options.map((option) => option.priceKrw),
        }));
      })
      .toEqual([{ name: "글렌피딕 12년", soldOut: false, prices: [9000, 18000] }]);
    expect((await publicMenu()).menuVersion).toBeGreaterThan(publishedVersion);
  });
});
