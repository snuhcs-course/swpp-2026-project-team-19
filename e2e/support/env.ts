import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

/** Ports of the E2E run, away from the usual development ports (8000, 5173, 54321). */
export const API_PORT = Number(process.env.E2E_API_PORT ?? 18000);
export const STUB_PORT = Number(process.env.E2E_STUB_PORT ?? 54399);

// 127.0.0.1 rather than localhost: the API's Content-Security-Policy allows exactly the SUPABASE_URL it was given,
// and both sides must spell the stub's origin the same way.
export const API_URL = `http://127.0.0.1:${API_PORT}`;
export const STUB_URL = `http://127.0.0.1:${STUB_PORT}`;

export const E2E_DIR = resolve(dirname(fileURLToPath(import.meta.url)), "..");
export const BACKEND_DIR = resolve(E2E_DIR, "../backend");
