"""Experiment A (2026-12-02): the matching LLM layer (M3a) through OpenRouter instead of the Gemini API.

    # A0: rescore the 2026-11-27 P59 runs from their caches (no API call)
    python ai/eval/i5_match_openrouter.py --conditions A0 --a0-dir <main checkout>/ai/runs/2026-11-27_i5_p31
    # count the calls to make and estimate their cost (no API call)
    python ai/eval/i5_match_openrouter.py --conditions A1 A2 A3 --check
    # run (resumes from the caches; stops before a call that could pass --cost-limit)
    python ai/eval/i5_match_openrouter.py --conditions A1 --runs 1 2
    # tables from the result files
    python ai/eval/i5_match_openrouter.py --report

The evaluation is ai/eval/i3_match_eval.py itself, with the command line of the P59 runs
(`--llm --server-steps --flag-non-whisky`, label input, dev/service, i3/full, i3/ops). Only
`i3_match_eval.make_llm` is replaced: the `MatchingLLM` behind the harness cache sends the same
system prompt and the same payload text to OpenRouter chat completions, with the layer's response
schema as a strict json_schema, `reasoning.effort` = the layer's thinking level (low), and
`provider: {data_collection: "deny", require_parameters: true}` (backend/app/extraction/openrouter.py).

Files under --out (default ai/runs/2026-12-02_i5_category_experiments/match_a):
  <cond>/cache_<set>_r<k>/<key>.json   one answer: the harness record + cost, tokens, generation id
  <cond>/<set>_r<k>.json               the harness result
  spend_ledger.jsonl                   one line per HTTP attempt (cost; worst case for an attempt that
                                       was given up and may still be billed)
The spending guard reads the ledger before every attempt and stops the run when the recorded
cost plus the worst case of the next call (input estimate + max_tokens of output) would pass
--cost-limit. Never prints the API key.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import statistics
import sys
import time
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

import i3_match_eval as i3

REPO_ROOT = i3.REPO_ROOT
DEFAULT_OUT = REPO_ROOT / "ai" / "runs" / "2026-12-02_i5_category_experiments" / "match_a"
LEDGER = "spend_ledger.jsonl"
MAX_TOKENS = 16000  # answer and reasoning together; the Gemini request of A0 had no cap
RETRIES = 3

# USD per token, https://openrouter.ai/api/v1/models on 2026-12-02 (worst-case guard and --check only;
# the reported cost is always OpenRouter's usage.cost).
CONDITIONS = {
    "A0": {"model": "gemini-3.1-flash-lite", "transport": "google"},
    "A1": {"model": "google/gemini-3.1-flash-lite", "transport": "openrouter", "in": 0.25e-6, "out": 1.5e-6},
    "A2": {"model": "google/gemini-3.8-flash", "transport": "openrouter", "in": 0.825e-6, "out": 4.125e-6},
    "A3": {"model": "openai/gpt-6.1-terra", "transport": "openrouter", "in": 1e-6, "out": 5e-6},
}
# set name -> (--set, --catalog, cache dir and result names of the P59 runs)
SETS = {"dev": ("dev", "service", "cache_dev_r{r}", "dev_service_r{r}"),
        "i3_full": ("i3", "full", "cache_full_label_r{r}", "i3_full_label_r{r}"),
        "i3_ops": ("i3", "ops", "cache_ops_label_r{r}", "i3_ops_label_r{r}")}


def openrouter_key() -> str:
    import os

    from dotenv import dotenv_values
    return (os.environ.get("OPENROUTER_API_KEY") or dotenv_values(REPO_ROOT / ".env").get("OPENROUTER_API_KEY")
            or "").strip()


def all_required(node):
    """OpenAI strict json_schema: every property is required and `default` is not allowed. The layer's
    schema has one optional field (`expansions`, default []); here the model must write it (it may be [])."""
    if isinstance(node, dict):
        node = {k: all_required(v) for k, v in node.items() if k != "default"}
        if node.get("type") == "object" and "properties" in node:
            node["required"] = list(node["properties"])
        return node
    return [all_required(v) for v in node] if isinstance(node, list) else node


def build_body(model: str, effort: str, prompt: str, payload: dict, schema: dict, *, strict_required: bool) -> dict:
    from app.extraction.openrouter import strict_schema
    schema = strict_schema(schema)
    if strict_required:
        schema = all_required(schema)
    return {
        "model": model,
        "messages": [{"role": "system", "content": prompt},
                     # the text the Gemini adapter sends as its one input part
                     {"role": "user", "content": json.dumps(payload, ensure_ascii=False)}],
        "response_format": {"type": "json_schema",
                            "json_schema": {"name": "matching_translation", "strict": True, "schema": schema}},
        "reasoning": {"effort": effort},
        "max_tokens": MAX_TOKENS,
        "provider": {"data_collection": "deny", "require_parameters": True},
        "usage": {"include": True},
    }


def input_tokens_upper(body: dict) -> int:
    """An upper estimate of the prompt tokens: one token per 2 UTF-8 bytes of the messages and the schema."""
    text = json.dumps([body["messages"], body["response_format"]], ensure_ascii=False)
    return len(text.encode("utf-8")) // 2


def worst_case_usd(body: dict, prices: dict) -> float:
    return input_tokens_upper(body) * prices["in"] + body["max_tokens"] * prices["out"]


def ledger_total(out_root: Path) -> float:
    path = out_root / LEDGER
    if not path.is_file():
        return 0.0
    return sum(json.loads(line).get("cost_usd") or 0.0 for line in path.read_text(encoding="utf-8").splitlines() if line)


def ledger_add(out_root: Path, entry: dict) -> None:
    out_root.mkdir(parents=True, exist_ok=True)
    with (out_root / LEDGER).open("a", encoding="utf-8", newline="\n") as f:
        f.write(json.dumps({"at": datetime.now(timezone.utc).isoformat(), **entry}, ensure_ascii=False) + "\n")


def input_sha(payload: dict) -> str:
    return hashlib.sha256(json.dumps(payload, ensure_ascii=False, sort_keys=True).encode("utf-8")).hexdigest()


def measured_tokens(out_root: Path) -> dict[str, tuple[int, int]]:
    """input SHA -> (largest prompt tokens, largest completion tokens) over the OpenRouter answers so far."""
    out: dict[str, tuple[int, int]] = {}
    for path in out_root.glob("A[1-9]/cache_*/*.json"):
        rec = json.loads(path.read_text(encoding="utf-8"))
        meta = rec["meta"]
        if meta.get("input_tokens") is None:
            continue
        sha = input_sha(rec["input"])
        old = out.get(sha, (0, 0))
        out[sha] = (max(old[0], meta["input_tokens"]), max(old[1], meta.get("output_tokens") or 0))
    return out


class OpenRouterMatchingLLM(i3.CachedMatchingLLM):
    """The harness cache (same key and record format; model = the OpenRouter slug) with the request sent
    to OpenRouter. `post(body) -> checked response body` is replaced in tests."""

    def __init__(self, cache_dir: Path, *, cond: str, set_name: str, run: int, out_root: Path, api_key: str,
                 effort: str, kinds: dict, cache_only: bool, max_calls: int, cost_limit: float,
                 strict_required: bool, post=None, sleep=time.sleep):
        spec = CONDITIONS[cond]
        super().__init__(None, cache_dir, [], model=spec["model"], thinking=effort, kinds=kinds,
                         cache_only=cache_only, max_calls=max_calls, min_interval=0.0, retries=RETRIES)
        self.cond, self.set_name, self.run, self.out_root = cond, set_name, run, out_root
        self.prices, self.cost_limit, self.strict_required = spec, cost_limit, strict_required
        self._api_key, self._post, self._sleep = api_key, post, sleep
        self.missing: list[dict] = []  # --check: the requests not in the cache
        self._tokens = measured_tokens(out_root) if cache_only else {}

    def generate_json(self, prompt: str, payload: dict, response_schema: dict) -> str:
        try:
            return super().generate_json(prompt, payload, response_schema)
        except i3.CacheMiss:
            body = build_body(self.model, self.thinking, prompt, payload, response_schema,
                              strict_required=self.strict_required)
            targets = sum(line["target"] for line in payload.get("lines", []))
            seen = self._tokens.get(input_sha(payload))
            if seen:  # the same input answered by another OpenRouter condition or run: tokens x 1.5
                est_in, est_out, basis = round(seen[0] * 1.1), round(seen[1] * 1.5) + 500, "measured"
            else:
                est_in, est_out, basis = input_tokens_upper(body) * 2 // 3, 120 * targets + 1500, "heuristic"
            self.missing.append({"targets": targets, "est_usd": est_in * self.prices["in"] + est_out * self.prices["out"],
                                 "worst_usd": worst_case_usd(body, self.prices), "basis": basis})
            raise

    def _send(self, body: dict) -> dict:
        if self._post is not None:
            return self._post(body)
        import httpx
        from app.extraction import openrouter as orr
        settings = orr.OpenRouterSettings(api_key=self._api_key, model=self.model, reasoning_effort=self.thinking,
                                          max_tokens=MAX_TOKENS, request_timeout_s=180, wall_timeout_s=200)
        return orr._checked(orr._post_with_deadline(httpx, body, settings))

    def _request(self, prompt: str, payload: dict, schema: dict, key: str) -> dict:
        import httpx
        from app.extraction import openrouter as orr
        from app.extraction.errors import ModelCallError
        body = build_body(self.model, self.thinking, prompt, payload, schema, strict_required=self.strict_required)
        worst = worst_case_usd(body, self.prices)
        base = {"cond": self.cond, "model": self.model, "set": self.set_name, "run": self.run, "key": key}
        attempts = 0
        while True:
            if self.api_calls >= self.max_calls:
                self.stopped = f"call cap {self.max_calls} reached"
                raise i3.StopRun(self.stopped)
            spent = ledger_total(self.out_root)
            if spent + worst > self.cost_limit:
                self.stopped = (f"cost limit: recorded ${spent:.4f} + worst case ${worst:.4f} of the next call "
                                f"> ${self.cost_limit:.2f}")
                raise i3.StopRun(self.stopped)
            attempts += 1
            self.api_calls += 1
            started_at = datetime.now(timezone.utc).isoformat()
            t0 = time.perf_counter()
            try:
                data = self._send(body)
            except orr.OpenRouterCreditError as error:
                ledger_add(self.out_root, {**base, "status": "http_402", "cost_usd": 0.0})
                self.stopped = f"credits: {str(error)[:200]}"
                raise i3.StopRun(self.stopped) from None
            except ModelCallError as error:  # not transient (HTTP 400, 404, ...): a bug of the request, not billed
                ledger_add(self.out_root, {**base, "status": "rejected", "cost_usd": 0.0, "error": str(error)[:300]})
                self.stopped = f"request rejected: {str(error)[:300]}"
                raise i3.StopRun(self.stopped) from None
            except (orr._Transient, orr.HardTimeout, httpx.TimeoutException, httpx.NetworkError) as error:
                # an attempt given up after it was sent may still be billed: counted at its worst case
                maybe_billed = isinstance(error, (orr.HardTimeout, httpx.ReadTimeout))
                ledger_add(self.out_root, {**base, "status": "abandoned" if maybe_billed else "transient",
                                           "cost_usd": worst if maybe_billed else 0.0,
                                           "error": f"{type(error).__name__}: {str(error)[:200]}"})
                self.counts["api_error"] += 1
                if attempts > self.retries:
                    self.counts["no_answer"] += 1
                    raise
                print(f"    OpenRouter retry {attempts}/{self.retries}: {type(error).__name__}: {str(error)[:120]}",
                      file=sys.stderr, flush=True)
                self._sleep(min(60, 5 * 2 ** (attempts - 1)))
                continue
            latency_ms = round((time.perf_counter() - t0) * 1000)
            a = orr.answer(data)
            cost = a["costUsd"]
            ledger_add(self.out_root, {**base, "status": "ok", "cost_usd": worst if cost is None else cost,
                                       "cost_reported": cost is not None, "generation_id": a["generationId"]})
            break
        self.counts["fresh"] += 1
        prompt_sha = i3.sha256_bytes(prompt.encode("utf-8"))
        return {"key": key, "kind": self.kinds.get(prompt_sha, "?"), "input": payload, "output_text": a["text"],
                "meta": {"model": self.model, "thinking_level": self.thinking, "prompt_sha256": prompt_sha,
                         "started_at": started_at, "latency_ms": latency_ms, "attempts": attempts,
                         "source": "i5_match_openrouter (OpenRouter chat completions)",
                         "input_tokens": a["inputTokens"], "output_tokens": a["outputTokens"],
                         "thought_tokens": a["thoughtTokens"], "cost_usd": cost, "generation_id": a["generationId"],
                         "provider": a["provider"], "served_model": a["model"], "finish_reason": a["finishReason"],
                         "max_tokens": MAX_TOKENS, "strict_required": self.strict_required,
                         "usage_raw": data.get("usage")}}


def harness_argv(set_name: str, run: int, cond_dir: Path, json_path: Path, *, cache_only: bool,
                 seed: Path | None = None) -> list[str]:
    set_, catalog, cache_name, _ = SETS[set_name]
    argv = ["--set", set_, "--catalog", catalog, "--llm", "--cache", str(cond_dir / cache_name.format(r=run)),
            "--server-steps", "--flag-non-whisky", "--max-calls", "400", "--json", str(json_path)]
    if seed is not None:
        argv += ["--seed-cache", str(seed)]
    if cache_only:
        argv.append("--cache-only")
    return argv


def run_one(args, cond: str, set_name: str, run: int) -> dict:
    """One harness run of a condition. Returns {"result": harness result or None, "llm": the LLM or None}."""
    cond_dir = args.out / cond
    name = SETS[set_name][3].format(r=run)
    json_path = cond_dir / (f"check_{name}.json" if args.check else f"{name}.json")
    if cond == "A0":
        if args.a0_dir is None:
            raise SystemExit("A0 needs --a0-dir (the 2026-11-27 run folder with cache_dev_r1, ...)")
        argv = harness_argv(set_name, run, cond_dir, json_path, cache_only=True,
                            seed=args.a0_dir / SETS[set_name][2].format(r=run))
        return {"result": i3.main(argv), "llm": None}
    made = {}

    def make_llm(harness_args, layer):
        from app.adapters.matching_llm import THINKING_LEVEL
        kinds = {i3.sha256_bytes(layer.load_prompt(layer.TRANSLATE_PROMPT).encode("utf-8")): "m3a",
                 i3.sha256_bytes(layer.load_prompt(layer.PICK_PROMPT).encode("utf-8")): "m3b"}
        key = "" if harness_args.cache_only else openrouter_key()
        if not harness_args.cache_only and not key:
            raise SystemExit("OPENROUTER_API_KEY is not set in the environment or the repo .env")
        made["llm"] = OpenRouterMatchingLLM(
            harness_args.cache, cond=cond, set_name=set_name, run=run, out_root=args.out, api_key=key,
            effort=THINKING_LEVEL, kinds=kinds, cache_only=harness_args.cache_only, max_calls=harness_args.max_calls,
            cost_limit=args.cost_limit, strict_required=cond in args.strict_required)
        return made["llm"]

    original = i3.make_llm
    i3.make_llm = make_llm
    try:
        result = i3.main(harness_argv(set_name, run, cond_dir, json_path, cache_only=args.check or args.cache_only))
    except SystemExit as error:  # --cache-only with misses: the harness wrote the result, then exits
        if not (args.check or args.cache_only):
            raise
        print(f"  ({error})")
        result = None
    finally:
        i3.make_llm = original
    if args.check and json_path.exists():
        json_path.unlink()
    return {"result": result, "llm": made.get("llm")}


# ---- report -------------------------------------------------------------------------------

def p95(values: list[float]) -> float:
    return sorted(values)[max(0, -(-95 * len(values) // 100) - 1)]  # as i3_match_eval


def run_metrics(out: Path, cond: str, set_name: str, run: int) -> dict | None:
    path = out / cond / (SETS[set_name][3].format(r=run) + ".json")
    if not path.is_file():
        return None
    result = json.loads(path.read_text(encoding="utf-8"))
    served, llm = result["server"]["all"], result["llm"]
    cache = out / cond / SETS[set_name][2].format(r=run)
    called = [p for p in llm["photo_runs"] if p.get("cache_key") and p["status"] in ("fresh", "cached")]
    records = [json.loads((cache / f"{p['cache_key']}.json").read_text(encoding="utf-8")) for p in called]
    costs = [r["meta"].get("cost_usd") for r in records]
    lat = [r["meta"]["latency_ms"] / 1000 for r in records if r["meta"].get("latency_ms") is not None]
    engine = Counter()
    for stats in llm["engine_stats"].values():
        engine.update(stats)
    photos = served["photos"]
    return {
        "complete": llm["complete"] and result["server"]["complete"], "stop_reason": llm["stop_reason"],
        "photos": photos, "lines": served["lines"], "fm": served["fm"], "fm_names": served["fm_names"],
        "correct": served["correct"], "known": served["known"], "wrong_cr": served["wrong_cr"],
        "totals": served["totals"], "owner_per_photo": served["owner_per_photo"],
        "hard_per_photo": served["hard_per_photo"], "confirm_per_photo": served["per_photo"]["confirm"],
        "calls": len(called), "calls_per_photo": len(called) / photos,
        "attempts": sum(r["meta"].get("attempts") or 1 for r in records), "engine": dict(engine),
        "finish": dict(Counter(str(r["meta"].get("finish_reason")) for r in records)) if cond != "A0" else None,
        "cost_usd": sum(costs) if records and all(c is not None for c in costs) else None,
        "latency_p50": statistics.median(lat) if lat else None, "latency_p95": p95(lat) if lat else None,
        "input_tokens": sum(r["meta"].get("input_tokens") or 0 for r in records),
        "output_tokens": sum(r["meta"].get("output_tokens") or 0 for r in records),
        "thought_tokens": sum(r["meta"].get("thought_tokens") or 0 for r in records),
        "rows": {(r["photo_id"], r["name"]): r for r in result["server"]["rows"]},
    }


def confirmed(row: dict) -> bool:
    return row["status"] in i3.CONFIRMED


def diff_rows(base: dict, other: dict) -> list[dict]:
    """Lines whose stored status or owner burden differs (the candidate list alone is not a change here)."""
    out = []
    for key, b in base.items():
        o = other[key]
        if (b["status"], b["burden"], b["outcome"]) != (o["status"], o["burden"], o["outcome"]):
            out.append({"photo_id": key[0], "name": key[1], "gold": b.get("gold_display") or b["gold"],
                        "base": b, "other": o})
    return out


def cell(row: dict) -> str:
    first = row["cands"].split(" || ")[0] if row["cands"] else "-"
    return f"{row['status']} / {row['burden']} ({first})"


def md(text) -> str:
    return str(text).replace("|", "\\|")


def report(out: Path, runs: list[int]) -> str:
    lines = []
    data = {(c, s, r): run_metrics(out, c, s, r) for c in CONDITIONS for s in SETS for r in runs}

    def fmt(value, digits=2, money=False) -> str:
        return "-" if value is None else (f"${value:.5f}" if money else f"{value:.{digits}f}")

    lines += ["## 조건 × 지표 (서버 단계 뒤 결과, 라벨 입력)", "",
              "| 조건 | 모델 | 셋 | 회차 | FM (틀린 확정) | Top-1 | 틀린 확인 권장 | 확인 필요 줄/사진 (그중 고르기·등록·틀림) | "
              "confirm/choose/register/wrong | 호출/사진 | 비용/사진 | 지연 중앙 / p95 (초) | 응답 ok/parse_error/error |",
              "|---|---|---|---|---|---|---|---|---|---|---|---|---|"]
    for (cond, set_name, run), m in data.items():
        if m is None:
            continue
        t, e = m["totals"], m["engine"]
        lines.append(
            f"| {cond} | `{CONDITIONS[cond]['model']}` | {set_name} | r{run}{'' if m['complete'] else ' (미완)'} | {m['fm']} | "
            f"{m['correct']}/{m['known']} | {m['wrong_cr']} | {fmt(m['owner_per_photo'])} ({fmt(m['hard_per_photo'])}) | "
            f"{t['confirm']}/{t['choose']}/{t['register']}/{t['wrong']} | {fmt(m['calls_per_photo'])} ({m['calls']}/{m['photos']}) | "
            f"{fmt(m['cost_usd'] / m['photos'] if m['cost_usd'] is not None else None, money=True)} | "
            f"{fmt(m['latency_p50'], 1)} / {fmt(m['latency_p95'], 1)} | "
            f"{e.get('ok', 0)}/{e.get('parse_error', 0)}/{e.get('error', 0)} |")

    lines += ["", "## A0 대비 (같은 회차끼리)", "",
              "| 조건 | 셋 | 회차 | FM 차이 | 새 틀린 확정 줄 | 사라진 맞는 확정 | 새 맞는 확정 | Top-1 차이 | 확인 필요 줄 차이 | 상태 바뀐 줄 |",
              "|---|---|---|---|---|---|---|---|---|---|"]
    changed: dict[tuple, list[dict]] = {}
    for (cond, set_name, run), m in data.items():
        base = data.get(("A0", set_name, run))
        if cond == "A0" or m is None or base is None:
            continue
        d = diff_rows(base["rows"], m["rows"])
        changed[(cond, set_name, run)] = d
        bad = lambda r: r["outcome"] in ("false_merge", "overconfident")  # noqa: E731
        new_fm = [x for x in d if bad(x["other"]) and not bad(x["base"])]
        lost = [x for x in d if confirmed(x["base"]) and x["base"]["outcome"] == "correct" and not confirmed(x["other"])]
        gained = [x for x in d if confirmed(x["other"]) and x["other"]["outcome"] == "correct" and not confirmed(x["base"])]
        owner = lambda mm: sum(mm["totals"].values())  # noqa: E731
        lines.append(f"| {cond} | {set_name} | r{run} | {m['fm'] - base['fm']:+d} | {len(new_fm)} | {len(lost)} | {len(gained)} | "
                     f"{m['correct'] - base['correct']:+d} | {owner(m) - owner(base):+d} | {len(d)} |")
    noise = []
    for set_name in SETS:
        a, b = data.get(("A0", set_name, runs[0])), data.get(("A0", set_name, runs[-1]))
        if a and b and runs[0] != runs[-1]:
            noise.append(f"{set_name} {len(diff_rows(a['rows'], b['rows']))}줄")
    if noise:
        lines += ["", f"참고(A0 안의 회차 간 흔들림, r{runs[0]} 대 r{runs[-1]}): " + ", ".join(noise)]

    lines += ["", "## 조건별 합계", "",
              "| 조건 | 호출(응답) | 시도 | 입력 토큰 | 출력 토큰 | 그중 추론 | 비용 합 | finish_reason |", "|---|---|---|---|---|---|---|---|"]
    for cond in CONDITIONS:
        ms = [m for (c, _, _), m in data.items() if c == cond and m is not None]
        if not ms:
            continue
        finish = Counter()
        for m in ms:
            finish.update(m["finish"] or {})
        cost = None if any(m["cost_usd"] is None for m in ms) else sum(m["cost_usd"] for m in ms)
        lines.append(f"| {cond} | {sum(m['calls'] for m in ms)} | {sum(m['attempts'] for m in ms)} | "
                     f"{sum(m['input_tokens'] for m in ms) or '-'} | {sum(m['output_tokens'] for m in ms) or '-'} | "
                     f"{sum(m['thought_tokens'] for m in ms) or '-'} | {'-' if cost is None else f'${cost:.4f}'} | "
                     f"{dict(finish) or '-'} |")

    lines += ["", "## 상태가 바뀐 줄 (A0 같은 회차 대비)", ""]
    for (cond, set_name, run), d in changed.items():
        lines += [f"### {cond} {set_name} r{run}: {len(d)}줄", ""]
        if d:
            lines += ["| 사진 | 줄 | 정답 | A0 | " + cond + " | 판정 A0 → " + cond + " |", "|---|---|---|---|---|---|"]
            lines += [f"| {md(x['photo_id'])} | {md(x['name'])} | {md(x['gold'])} | {md(cell(x['base']))} | {md(cell(x['other']))} | "
                      f"{x['base']['outcome']} → {x['other']['outcome']} |" for x in d]
            lines.append("")
    return "\n".join(lines) + "\n"


# ---- main ---------------------------------------------------------------------------------

def parse_args(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--conditions", nargs="+", choices=list(CONDITIONS), default=[])
    ap.add_argument("--runs", nargs="+", type=int, default=[1, 2])
    ap.add_argument("--sets", nargs="+", choices=list(SETS), default=list(SETS))
    ap.add_argument("--out", type=Path, default=DEFAULT_OUT)
    ap.add_argument("--a0-dir", type=Path, help="A0: the 2026-11-27 P59 run folder (read only; its caches are the seed)")
    ap.add_argument("--check", action="store_true", help="count the calls to make and estimate the cost; no API call")
    ap.add_argument("--cache-only", action="store_true", help="score from the caches; no API call")
    ap.add_argument("--cost-limit", type=float, default=5.0,
                    help="USD: stop before a call when the ledger total plus that call's worst case would pass it")
    ap.add_argument("--strict-required", nargs="*", default=["A3"], choices=list(CONDITIONS),
                    help="conditions whose schema lists every property as required (OpenAI strict mode)")
    ap.add_argument("--report", action="store_true", help="print the tables of the result files (Markdown)")
    ap.add_argument("--report-file", type=Path)
    return ap.parse_args(argv)


def main(argv=None) -> None:
    args = parse_args(argv)
    args.out = args.out.resolve()
    total_missing, total_est, total_worst = 0, 0.0, 0.0
    for run in args.runs:  # run 1 of every condition before run 2
        for cond in args.conditions:
            for set_name in args.sets:
                print(f"== {cond} {set_name} r{run} ({CONDITIONS[cond]['model']})", flush=True)
                done = run_one(args, cond, set_name, run)
                llm = done["llm"]
                if args.check and llm is not None:
                    est, worst = sum(m["est_usd"] for m in llm.missing), sum(m["worst_usd"] for m in llm.missing)
                    basis = Counter(m["basis"] for m in llm.missing)
                    print(f"  check: {len(llm.missing)} calls to make, estimate ${est:.4f} ({dict(basis)}), worst case ${worst:.4f}")
                    total_missing, total_est, total_worst = total_missing + len(llm.missing), total_est + est, total_worst + worst
                if llm is not None and llm.stopped:
                    print(f"STOPPED: {llm.stopped}", flush=True)
                    print(f"recorded cost under {args.out.name}: ${ledger_total(args.out):.4f}")
                    raise SystemExit(2)
    if args.check:
        print(f"check total: {total_missing} calls, estimate ${total_est:.4f}, worst case ${total_worst:.4f}; "
              f"recorded so far ${ledger_total(args.out):.4f}, limit ${args.cost_limit:.2f}")
    elif args.conditions:
        print(f"recorded cost under {args.out.name}: ${ledger_total(args.out):.4f}")
    if args.report:
        text = report(args.out, args.runs)
        if args.report_file:
            args.report_file.write_text(text, encoding="utf-8", newline="\n")
        else:
            print(text)


if __name__ == "__main__":
    main()
