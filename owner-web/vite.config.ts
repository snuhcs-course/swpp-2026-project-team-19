import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

// The API serves the build at /owner/ (backend/app/owner_web). In development, `npm run dev` serves the
// page here and forwards the API and the page's config to a local backend, so the code only uses
// relative paths and never names a server.
const apiTarget = process.env.BOTTLEMAP_DEV_API ?? "http://localhost:8000";

export default defineConfig({
  base: "/owner/",
  plugins: [react()],
  server: {
    proxy: {
      "/api": apiTarget,
      "/owner/config.js": apiTarget,
      // The privacy policy page the owner web links to (backend/app/privacy).
      "/privacy": apiTarget,
    },
  },
  build: {
    outDir: "dist",
    emptyOutDir: true,
    // supabase-js (Google sign-in) makes up most of the bundle: about 170 kB gzipped in all. Warn again
    // only when the page grows well past that.
    chunkSizeWarningLimit: 800,
  },
  test: {
    environment: "jsdom",
    setupFiles: ["./src/test/setup.ts"],
    // `npm run coverage` (I5-P67). The thresholds were set before the first measurement, so they say what the
    // tests should reach, not what they happened to reach; CI fails below them.
    coverage: {
      provider: "v8",
      include: ["src/**/*.{ts,tsx}"],
      exclude: [
        "src/**/*.test.{ts,tsx}",
        "src/test/**", // MSW server, fake gateway and render helpers used only by the tests
        "src/**/*.d.ts", // types only (the generated src/api/schema.d.ts)
        "src/main.tsx", // the entry point: mounts the app into index.html
      ],
      reporter: ["text-summary", "text", "html", "json-summary"],
      reportsDirectory: "coverage",
      thresholds: { statements: 80, lines: 80, functions: 80, branches: 70 },
    },
  },
});
