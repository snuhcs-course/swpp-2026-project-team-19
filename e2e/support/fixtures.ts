import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { randomUUID } from "node:crypto";
import { test as base, expect, type Browser, type BrowserContext, type Page } from "@playwright/test";
import { API_URL, BACKEND_DIR, STUB_URL } from "./env";

/** A Google account as the Supabase stub signs it in (e2e/stub/supabase.mjs). */
export interface Account {
  sub: string;
  email: string;
  name: string;
}

function account(role: string, name: string): Account {
  // A new subject per test, so the API's per-user daily limits never carry over between tests.
  return { sub: randomUUID(), email: `${role}-${Date.now()}@e2e.bottlemap.test`, name };
}

/**
 * The supabase-js build /admin loads from jsDelivr (backend/app/admin/static/index.html), served from
 * node_modules instead: the bytes are the same npm file, so the page's Subresource Integrity check still passes.
 */
const ADMIN_SUPABASE_JS = "https://cdn.jsdelivr.net/npm/@supabase/supabase-js@2.45.4/dist/umd/supabase.js";
const adminSupabaseJs = readFileSync(createRequire(import.meta.url).resolve("supabase-js-admin/dist/umd/supabase.js"));

const LOCAL_HOSTS = new Set(["127.0.0.1", "localhost", "[::1]"]);

/**
 * Keeps the browser on this machine: only the API and the stub answer; any other request (Google, Supabase,
 * Kakao, a CDN) is aborted and recorded, and the test fails if there was one.
 */
async function localOnly(context: BrowserContext, blocked: string[]): Promise<void> {
  await context.route(
    (url) => !LOCAL_HOSTS.has(url.hostname) && url.protocol !== "data:" && url.protocol !== "blob:",
    async (route) => {
      const url = route.request().url();
      if (url === ADMIN_SUPABASE_JS) {
        await route.fulfill({
          body: adminSupabaseJs,
          contentType: "text/javascript",
          headers: { "access-control-allow-origin": "*" },
        });
        return;
      }
      blocked.push(url);
      await route.abort("blockedbyclient");
    },
  );
}

/** Makes the next "Google로 로그인" in this context come back as `who` (the stub reads this cookie). */
async function signInAs(context: BrowserContext, who: Account): Promise<void> {
  await context.addCookies([
    { name: "e2e_login", value: Buffer.from(JSON.stringify(who)).toString("base64url"), url: STUB_URL },
  ]);
}

/** An access token for `who`, signed by the stub, for calling the API directly. */
export async function apiToken(who: Account): Promise<string> {
  const response = await fetch(`${STUB_URL}/__e2e/token`, { method: "POST", body: JSON.stringify(who) });
  expect(response.ok).toBeTruthy();
  return ((await response.json()) as { accessToken: string }).accessToken;
}

/** GET an API path as `who` (or as a guest) and return the JSON. */
export async function apiGet<T = unknown>(path: string, who?: Account): Promise<T> {
  const headers: Record<string, string> = { Accept: "application/json" };
  if (who) headers.Authorization = `Bearer ${await apiToken(who)}`;
  const response = await fetch(`${API_URL}${path}`, { headers });
  expect(response.status, `GET ${path}`).toBe(200);
  return (await response.json()) as T;
}

function resetDatabase(operators: Account[]): void {
  const args = ["run", "python", "../e2e/backend/e2e_db.py", "reset"];
  for (const operator of operators) args.push("--operator", operator.sub, operator.email, operator.name);
  execFileSync("uv", args, { cwd: BACKEND_DIR, stdio: "pipe" });
}

export interface Role {
  account: Account;
  context: BrowserContext;
  page: Page;
}

interface Fixtures {
  owner: Role;
  operator: Role;
  blockedRequests: string[];
}

async function openRole(browser: Browser, who: Account, blocked: string[]): Promise<Role> {
  const context = await browser.newContext({ baseURL: API_URL, locale: "ko-KR", timezoneId: "Asia/Seoul" });
  await localOnly(context, blocked);
  await signInAs(context, who);
  return { account: who, context, page: await context.newPage() };
}

/**
 * Each test starts from an empty E2E database (the catalogue only) with one operator in it, and gets two
 * browsers that share nothing: `owner` (an ordinary Google account) and `operator`.
 */
export const test = base.extend<Fixtures & { database: Account }>({
  blockedRequests: async ({}, use) => {
    const blocked: string[] = [];
    await use(blocked);
    expect(blocked, "requests that would have left this machine").toEqual([]);
  },
  database: async ({}, use) => {
    const operator = account("operator", "E2E 운영자");
    resetDatabase([operator]);
    await use(operator);
  },
  owner: async ({ browser, blockedRequests, database: _ }, use) => {
    const role = await openRole(browser, account("owner", "E2E 사장"), blockedRequests);
    await use(role);
    await role.context.close();
  },
  operator: async ({ browser, blockedRequests, database }, use) => {
    const role = await openRole(browser, database, blockedRequests);
    await use(role);
    await role.context.close();
  },
});

export { expect };
