// `npm run e2e` (from e2e/): everything the browser tests need, then the tests. Arguments after `--` go to
// Playwright, e.g. `npm run e2e -- --headed` or `npm run e2e -- --ui`.
//
// 1. Builds the owner web (owner-web/dist), which the API serves at /owner/.
// 2. Installs Playwright's Chromium if it is missing.
// 3. Rebuilds the E2E database (bottlemap_e2e): migrations and the catalogue (e2e/backend/e2e_db.py).
// 4. Runs Playwright, which starts the Supabase stub and the API (playwright.config.ts) and resets the
//    database before each test.

import { spawnSync } from "node:child_process";
import { existsSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const e2eDir = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const ownerWebDir = resolve(e2eDir, "../owner-web");
const backendDir = resolve(e2eDir, "../backend");

function run(label, command, args, cwd) {
  console.log(`\n[e2e] ${label}`);
  const result = spawnSync(command, args, { cwd, stdio: "inherit" });
  if (result.error) {
    console.error(`[e2e] could not run ${command}: ${result.error.message}`);
    process.exit(1);
  }
  if (result.status !== 0) process.exit(result.status ?? 1);
}

if (!existsSync(resolve(ownerWebDir, "node_modules"))) run("installing the owner web's packages", "npm", ["ci"], ownerWebDir);
run("building the owner web", "npm", ["run", "build"], ownerWebDir);
if (!existsSync(resolve(e2eDir, "node_modules"))) run("installing the E2E packages", "npm", ["ci"], e2eDir);
run("checking Playwright's Chromium", "npx", ["playwright", "install", "chromium"], e2eDir);
run("preparing the E2E database", "uv", ["run", "python", "../e2e/backend/e2e_db.py", "prepare"], backendDir);
run("running the browser tests", "npx", ["playwright", "test", ...process.argv.slice(2)], e2eDir);
