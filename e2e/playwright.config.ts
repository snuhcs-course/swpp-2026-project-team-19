import { defineConfig, devices } from "@playwright/test";
import { API_PORT, API_URL, BACKEND_DIR, STUB_PORT, STUB_URL } from "./support/env";

// Run with `npm run e2e` (scripts/run.mjs), which builds the owner web and prepares the E2E database first.
// `npx playwright test` alone expects both to be done already.
export default defineConfig({
  testDir: "./tests",
  // One API process and one database: the tests reset it, so they run one at a time.
  workers: 1,
  fullyParallel: false,
  forbidOnly: !!process.env.CI,
  retries: 0,
  timeout: 120_000,
  expect: { timeout: 15_000 },
  // On GitHub Actions a failure is also annotated on the line of the test.
  reporter: [["list"], ["html", { open: "never", outputFolder: "playwright-report" }], ...(process.env.GITHUB_ACTIONS ? [["github"] as const] : [])],
  outputDir: "test-results",
  use: {
    ...devices["Desktop Chrome"],
    baseURL: API_URL,
    locale: "ko-KR",
    timezoneId: "Asia/Seoul",
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
  },
  webServer: [
    {
      name: "supabase-stub",
      command: "node stub/supabase.mjs",
      url: `${STUB_URL}/__e2e/health`,
      env: { STUB_PORT: String(STUB_PORT) },
      // Never sign in against something else that happens to listen on the port.
      reuseExistingServer: false,
      stdout: "ignore",
    },
    {
      name: "api",
      command: "uv run python ../e2e/backend/serve.py",
      cwd: BACKEND_DIR,
      url: `${API_URL}/health`,
      env: { SUPABASE_URL: STUB_URL, E2E_API_PORT: String(API_PORT) },
      reuseExistingServer: false,
      timeout: 60_000,
      stdout: "ignore",
    },
  ],
});
