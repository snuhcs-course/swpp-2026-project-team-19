// A local stand-in for Supabase Auth, for the E2E run only. Node built-ins only; nothing leaves the machine.
//
//   STUB_PORT=54399 node e2e/stub/supabase.mjs
//
// It plays both sides of the Google login, as the deployed pages see Supabase:
// - The API verifies tokens with the public key it reads from /auth/v1/.well-known/jwks.json
//   (backend/app/adapters/auth_keys.py), as with Supabase. The key pair is made at start-up and the private key
//   never leaves this process, like the `supabase` fixture of backend/tests/conftest.py.
// - The pages (owner web and /admin) run the real supabase-js PKCE flow against it: "Google로 로그인" leaves for
//   /auth/v1/authorize, which comes straight back with a code instead of showing Google, and supabase-js trades
//   the code at /auth/v1/token. The account is the one the test put in the `e2e_login` cookie (e2e/fixtures.ts).
//
// Tests also ask POST /__e2e/token for a token of an account, to call the API directly.

import { createHash, generateKeyPairSync, randomBytes, randomUUID, sign } from "node:crypto";
import { createServer } from "node:http";

const port = Number(process.env.STUB_PORT ?? 54399);
const url = `http://127.0.0.1:${port}`;
const issuer = `${url}/auth/v1`;
const kid = "e2e-key-1";
const { privateKey, publicKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
const jwk = { ...publicKey.export({ format: "jwk" }), kid, alg: "ES256", use: "sig" };

const TOKEN_SECONDS = 3600;
const codes = new Map(); // auth code -> { account, challenge, method }
const refreshTokens = new Map(); // refresh token -> account

const b64url = (data) => Buffer.from(data).toString("base64url");

function accessToken(account) {
  const now = Math.floor(Date.now() / 1000);
  const header = { alg: "ES256", typ: "JWT", kid };
  const claims = {
    iss: issuer,
    aud: "authenticated",
    sub: account.sub,
    iat: now,
    exp: now + TOKEN_SECONDS,
    role: "authenticated",
    email: account.email,
    user_metadata: { name: account.name, full_name: account.name },
    app_metadata: { provider: "google", providers: ["google"] },
    is_anonymous: false,
  };
  const input = `${b64url(JSON.stringify(header))}.${b64url(JSON.stringify(claims))}`;
  const signature = sign("sha256", Buffer.from(input), { key: privateKey, dsaEncoding: "ieee-p1363" });
  return `${input}.${b64url(signature)}`;
}

function user(account) {
  const created = "2026-12-01T00:00:00Z";
  return {
    id: account.sub,
    aud: "authenticated",
    role: "authenticated",
    email: account.email,
    email_confirmed_at: created,
    app_metadata: { provider: "google", providers: ["google"] },
    user_metadata: { name: account.name, full_name: account.name, email: account.email },
    identities: [],
    created_at: created,
    updated_at: created,
    is_anonymous: false,
  };
}

function session(account) {
  const refresh = b64url(randomBytes(24));
  refreshTokens.set(refresh, account);
  return {
    access_token: accessToken(account),
    token_type: "bearer",
    expires_in: TOKEN_SECONDS,
    expires_at: Math.floor(Date.now() / 1000) + TOKEN_SECONDS,
    refresh_token: refresh,
    user: user(account),
  };
}

function parseAccount(value) {
  try {
    const account = JSON.parse(Buffer.from(value, "base64url").toString("utf8"));
    if (typeof account.sub === "string" && typeof account.email === "string" && typeof account.name === "string") return account;
  } catch {
    // fall through
  }
  return null;
}

function cookie(request, name) {
  for (const part of (request.headers.cookie ?? "").split(";")) {
    const [key, ...rest] = part.trim().split("=");
    if (key === name) return rest.join("=");
  }
  return null;
}

async function body(request) {
  const chunks = [];
  for await (const chunk of request) chunks.push(chunk);
  const text = Buffer.concat(chunks).toString("utf8");
  if (!text) return {};
  try {
    return JSON.parse(text);
  } catch {
    return Object.fromEntries(new URLSearchParams(text));
  }
}

function send(response, status, payload, headers = {}) {
  response.writeHead(status, { "content-type": "application/json", ...headers });
  response.end(payload === undefined ? "" : JSON.stringify(payload));
}

const authError = (response, status, code, message) => send(response, status, { code: status, error_code: code, msg: message });

const server = createServer(async (request, response) => {
  // supabase-js calls from the pages' origin with its own headers.
  response.setHeader("access-control-allow-origin", request.headers.origin ?? "*");
  response.setHeader("access-control-allow-credentials", "true");
  response.setHeader("access-control-allow-methods", "GET, POST, PUT, DELETE, OPTIONS");
  response.setHeader("access-control-allow-headers", request.headers["access-control-request-headers"] ?? "*");
  if (request.method === "OPTIONS") return send(response, 204);

  const { pathname, searchParams } = new URL(request.url, url);
  try {
    if (request.method === "GET" && pathname === "/auth/v1/.well-known/jwks.json") {
      return send(response, 200, { keys: [jwk] });
    }

    if (request.method === "GET" && pathname === "/auth/v1/authorize") {
      const account = parseAccount(cookie(request, "e2e_login") ?? "");
      const redirectTo = searchParams.get("redirect_to");
      if (!account || !redirectTo) {
        response.writeHead(400, { "content-type": "text/plain; charset=utf-8" });
        return response.end("e2e stub: no e2e_login cookie or redirect_to; the test must sign in through e2e/fixtures.ts");
      }
      const code = randomUUID();
      codes.set(code, {
        account,
        challenge: searchParams.get("code_challenge"),
        method: (searchParams.get("code_challenge_method") ?? "plain").toLowerCase(),
      });
      const target = new URL(redirectTo);
      target.searchParams.set("code", code);
      response.writeHead(302, { location: target.toString() });
      return response.end();
    }

    if (request.method === "POST" && pathname === "/auth/v1/token") {
      const grant = searchParams.get("grant_type");
      const data = await body(request);
      if (grant === "pkce") {
        const pending = codes.get(data.auth_code);
        codes.delete(data.auth_code);
        if (!pending) return authError(response, 400, "flow_state_not_found", "invalid flow state, no valid flow state found");
        const verifier = String(data.code_verifier ?? "");
        const expected = pending.method === "s256" ? createHash("sha256").update(verifier).digest("base64url") : verifier;
        if (pending.challenge && expected !== pending.challenge) {
          return authError(response, 400, "bad_code_verifier", "code challenge does not match previously saved code verifier");
        }
        return send(response, 200, session(pending.account));
      }
      if (grant === "refresh_token") {
        const account = refreshTokens.get(data.refresh_token);
        refreshTokens.delete(data.refresh_token);
        if (!account) return authError(response, 400, "refresh_token_not_found", "Invalid Refresh Token: Refresh Token Not Found");
        return send(response, 200, session(account));
      }
      return authError(response, 400, "unsupported_grant_type", `unsupported grant_type ${grant}`);
    }

    if (request.method === "GET" && pathname === "/auth/v1/user") {
      const token = (request.headers.authorization ?? "").replace(/^Bearer /, "");
      const claims = JSON.parse(Buffer.from(token.split(".")[1] ?? "", "base64url").toString("utf8") || "null");
      if (!claims?.sub) return authError(response, 401, "bad_jwt", "invalid JWT");
      return send(response, 200, user({ sub: claims.sub, email: claims.email, name: claims.user_metadata?.name ?? "" }));
    }

    if (request.method === "POST" && pathname === "/auth/v1/logout") return send(response, 204);

    if (request.method === "POST" && pathname === "/__e2e/token") {
      const account = await body(request);
      if (!parseAccount(Buffer.from(JSON.stringify(account)).toString("base64url"))) return send(response, 400, { error: "sub, email and name" });
      return send(response, 200, { accessToken: accessToken(account) });
    }

    if (request.method === "GET" && pathname === "/__e2e/health") return send(response, 200, { ok: true });

    return send(response, 404, { error: `e2e stub has no ${request.method} ${pathname}` });
  } catch (error) {
    return send(response, 500, { error: String(error) });
  }
});

server.listen(port, "127.0.0.1", () => console.log(`Supabase stub on ${url}`));
