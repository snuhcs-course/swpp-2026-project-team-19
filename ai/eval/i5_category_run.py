"""I5 category experiments (2026-12-02): run the extraction prompts over E1 + E2 through OpenRouter.

    python ai/eval/i5_category_run.py ocr --photos alpha                       # CLOVA, new photos only
    python ai/eval/i5_category_run.py extract --prompt v2.2 --model google/gemini-3.8-flash --check
    python ai/eval/i5_category_run.py extract --prompt v2.2 --model google/gemini-3.8-flash --runs 1
    python ai/eval/i5_category_run.py classify --from-prompt v2.1 --from-model google/gemini-3.8-flash
    python ai/eval/i5_category_run.py spend
    python ai/eval/i5_category_run.py records --prompt v2.2 --model google/gemini-3.8-flash --to <dir>

Photo sets: `e1` is the 52 labeled photos (i5_category_labels.e1_photos), `alpha` its 2 alpha
photos, `e2` the new non-whisky set (eval/labels_e2_v1_DRAFT.json lists file and SHA-256; the
photos are in <data_dir>/eval_photos_e2 and are never committed).

`extract` sends what the server sends (backend/app/extraction: the prepared photo, the OCR lines
from the CLOVA cache, the prompt as the system message, strict json_schema, reasoning medium,
max_tokens 48000, `provider: {data_collection: deny, require_parameters: true}`), one call per
photo and run. Prompt v2.1 uses the server's schema; v2.2 and v2.2-c2 use ExtractionV22 below
(category of 8, subtype of 12, cocktail base, base_source and glass). An answer cut at max_tokens
or outside the schema is asked for once more; a wrong value is never retried. Records go to
<out>/extract/<prompt>/<model>/<stem>_r<run>.json and an existing record is kept.

`classify` is experiment B2: the lines of a recorded v2.1 answer and the OCR text (no photo) go to
flash-lite, which returns category, subtype, base and glass per line. One call per photo.

`records` writes the regression check's replay records of the alpha photos from kept `extract`
records (ai/regression/regression.py SOURCES["alpha"]). No call.

Spending guard: OpenRouter's own usage of the key is read before every call. A call is made only
while (usage now - USAGE_AT_START) + the most the call can cost (every request it can send, also
the ones sent again after a failure) stays within SPEND_LIMIT_USD;
the recorded costs under <out> are checked the same way, and so is the worst cost of the calls
other workers have in flight (i5_spend_guard). CLOVA calls are counted in
<out>/clova_calls.jsonl and stop at CLOVA_CALL_LIMIT.

Keys are read from the repo .env and are never printed or written.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path
from typing import Literal, Optional

REPO_ROOT = Path(__file__).resolve().parents[2]
for _p in ("ai/regression", "ai/eval", "ai/extract", "backend"):
    sys.path.insert(0, str(REPO_ROOT / _p))

import httpx  # noqa: E402
from pydantic import BaseModel, ValidationError, model_validator  # noqa: E402

import i5_category_labels as labels_mod  # noqa: E402
from i5_spend_guard import SpendGuard  # noqa: E402
import run_extraction as rx  # noqa: E402
from app.extraction import openrouter  # noqa: E402
from app.extraction.clova import ocr_image  # noqa: E402
from app.extraction.errors import ModelCallError  # noqa: E402
from app.extraction.hybrid import HybridItem, run_ocr, user_text  # noqa: E402
from app.extraction.hybrid_v2 import HybridExtractionV2  # noqa: E402
from app.extraction.image import prepare_image  # noqa: E402

OUT = REPO_ROOT / "ai" / "runs" / "2026-12-02_i5_category_experiments"
USAGE_AT_START = 9.010922425   # the key's usage read on 2026-12-02 before the first call of this work
SPEND_LIMIT_USD = 30.0
CLOVA_CALL_LIMIT = 15
REASONING = "medium"
MAX_TOKENS = 48000
INPUT_TOKENS_BOUND = 30000
# `call` asks for an answer at most twice, and each ask sends the request up to three times when
# the connection fails. worst_case counts all six.
ASKS = 2
SENDS_PER_ASK = 3
# model -> list price per 1M tokens (input, output), read from the models API on 2026-12-02
MODELS = {
    "google/gemini-3.8-flash": (0.825, 4.125),
    "google/gemini-3.7-flash": (0.75, 3.75),
    "anthropic/claude-sonnet-5.5": (2.0, 10.0),
    "openai/gpt-6.1-terra": (1.0, 5.0),
    "google/gemini-3.5-flash-lite": (0.3, 2.5),
}
B2_MODEL = "google/gemini-3.5-flash-lite"
EXTRACTION_DIR = REPO_ROOT / "backend" / "app" / "extraction"
E2_LABELS = REPO_ROOT / "eval" / "labels_e2_v1_DRAFT.json"
E2_PHOTO_DIR = "eval_photos_e2"

# The v2.2 answer model lives with the server code since v2.2 was registered there; the names are
# the ones this script sent (they are titles in the response schema).
from app.extraction.hybrid_v2_2 import Base, Category, ExtractionV22, Glass, Subtype  # noqa: E402


class LineKind(BaseModel):
    index: int
    category: Category
    subtype: Subtype
    base: Optional[Base]
    base_source: Optional[Literal["written", "inferred"]]
    glass: Optional[Glass]


class LineKinds(BaseModel):
    lines: list[LineKind]


def line_kinds_for(count: int) -> type[LineKinds]:
    """LineKinds that also needs one answer for each of the `count` lines: an answer that leaves a
    line out, repeats one or numbers one that was not sent is a format failure, asked for again."""
    class ExactLineKinds(LineKinds):
        @model_validator(mode="after")
        def _one_answer_per_line(self):
            if sorted(line.index for line in self.lines) != list(range(1, count + 1)):
                raise ValueError(f"the answer does not have exactly the lines 1..{count}")
            return self
    return ExactLineKinds


PROMPTS = {
    "v2.1": (EXTRACTION_DIR / "hybrid_prompt_v2_1.md", HybridExtractionV2),
    "v2.2": (EXTRACTION_DIR / "hybrid_prompt_v2_2.md", ExtractionV22),
    "v2.2-c2": (REPO_ROOT / "ai" / "eval" / "i5_prompt_v2_2_c2.md", ExtractionV22),
}
B2_PROMPT = REPO_ROOT / "ai" / "eval" / "i5_prompt_b2_classify.md"



def read_lf(path: Path) -> str:
    return path.read_bytes().decode("utf-8").replace("\r\n", "\n")


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def data_dir() -> Path:
    from extract import data_dir as default_data_dir
    return default_data_dir()


def secret(name: str) -> str:
    from dotenv import dotenv_values
    value = (dotenv_values(REPO_ROOT / ".env").get(name) or "").strip()
    if not value:
        raise SystemExit(f"{name} is not set in the repo .env")
    return value


# ---- photos ---------------------------------------------------------------------------------

def photos(which: str) -> list[dict]:
    """{"photo_id", "file", "photo_dir", "stem", "set"} of a photo set: e1, alpha, e2 or all."""
    out = []
    if which in ("e1", "alpha", "all"):
        for p in labels_mod.e1_photos():
            if which != "alpha" or p["label_set"] == "alpha":
                out.append({"photo_id": p["photo_id"], "file": p["file"], "photo_dir": p["photo_dir"], "set": "e1"})
    if which in ("e2", "all") and E2_LABELS.exists():
        for p in json.loads(E2_LABELS.read_text(encoding="utf-8"))["photos"]:
            out.append({"photo_id": p["photo_id"], "file": p["file"], "photo_dir": E2_PHOTO_DIR, "set": "e2",
                        "sha256": p["sha256"]})
    for p in out:
        p["stem"] = Path(p["file"]).stem
    return out


def cache_path(root: Path, photo: dict) -> Path:
    return root / "ocr_cache" / f"{photo['stem']}__table-off.json"


def sent_to_ocr(path: Path) -> tuple[bytes, str, bytes]:
    """(prepared image, its mime, the bytes the server sends to CLOVA) of a photo file."""
    prepared, mime = prepare_image(path.read_bytes(), rx.MIME_TYPES[path.suffix.lower()])
    return prepared, mime, ocr_image(prepared, mime)[0]


def inputs(photo: dict, root: Path) -> dict:
    """What a call sends for one photo: the prepared image and the OCR line table from the cache.
    Stops when the cache was not made from this photo."""
    path = root / photo["photo_dir"] / photo["file"]
    if photo.get("sha256") and sha256(path.read_bytes()) != photo["sha256"]:
        raise SystemExit(f"{photo['photo_id']}: {path} is not the listed photo")
    cache = json.loads(cache_path(root, photo).read_text(encoding="utf-8"))
    sent = sha256(sent_to_ocr(path)[2])
    if cache.get("meta", {}).get("sent_sha256") != sent:
        raise SystemExit(f"{photo['photo_id']}: the OCR cache was not made from this photo")
    ocr = run_ocr(path.read_bytes(), rx.MIME_TYPES[path.suffix.lower()], rx.REPLAY_CLOVA, rx.ReplayOcr(cache))
    return {"image": ocr["prepared"], "mime": ocr["preparedMime"], "table": ocr["table"],
            "image_sha256": sha256(ocr["prepared"])}


# ---- CLOVA ----------------------------------------------------------------------------------

def clova_calls(out: Path) -> int:
    log = out / "clova_calls.jsonl"
    return len(log.read_text(encoding="utf-8").splitlines()) if log.exists() else 0


def cmd_ocr(args) -> int:
    """One CLOVA call for each photo of the set without a cache (table detection off, as the server)."""
    from app.extraction.clova import ClovaSettings, call_ocr, image_result
    root = data_dir()
    todo = [p for p in photos(args.photos) if not cache_path(root, p).exists()]
    print(f"photos without an OCR cache: {[p['stem'] for p in todo]}; CLOVA calls so far {clova_calls(args.out)} of {CLOVA_CALL_LIMIT}")
    if args.check or not todo:
        return 0
    url = secret("CLOVA_OCR_INVOKE_URL").rstrip("/")
    settings = ClovaSettings(invoke_url=url if url.endswith("/general") else url + "/general",
                             secret=secret("CLOVA_OCR_SECRET"), max_attempts=1)
    args.out.mkdir(parents=True, exist_ok=True)
    for photo in todo:
        if clova_calls(args.out) >= CLOVA_CALL_LIMIT:
            print(f"stopped before {photo['stem']}: CLOVA call limit {CLOVA_CALL_LIMIT} reached")
            return 1
        path = root / photo["photo_dir"] / photo["file"]
        prepared, mime, sent = sent_to_ocr(path)
        started = datetime.now(timezone.utc).isoformat()
        with (args.out / "clova_calls.jsonl").open("a", encoding="utf-8") as log:  # counted before the call
            log.write(json.dumps({"at": started, "photo": photo["stem"]}, ensure_ascii=False) + "\n")
        ocr = call_ocr(settings, prepared, mime)
        image = image_result(ocr["response"])
        record = {"meta": {
            "source_image": photo["file"], "source_sha256": sha256(path.read_bytes()),
            "prepared_sha256": sha256(prepared), "sent_sha256": sha256(sent), "sent_size": list(ocr["sentSize"]),
            "resized": sent != prepared, "table_detection": False, "version": "V2", "lang": "ko",
            "started_at": started, "latency_ms": ocr["latencyMs"], "attempts": ocr["attempts"],
            "infer_result": image.get("inferResult"), "n_fields": len(image.get("fields") or []),
            "n_tables": len(image.get("tables") or []),
            "made_by": "ai/eval/i5_category_run.py (backend app.extraction.clova.call_ocr)"},
            "response": ocr["response"]}
        cache_path(root, photo).write_bytes(json.dumps(record, ensure_ascii=False, indent=1).encode("utf-8"))
        print(f"{photo['stem']}: {record['meta']['infer_result']}, fields {record['meta']['n_fields']}, {ocr['latencyMs']} ms", flush=True)
    return 0


# ---- spending -------------------------------------------------------------------------------

def key_usage(key: str) -> float:
    response = httpx.get("https://openrouter.ai/api/v1/key", headers={"Authorization": f"Bearer {key}"}, timeout=30)
    return float(response.json()["data"]["usage"])


def recorded_cost(out: Path) -> float:
    total = 0.0
    for path in list(out.glob("extract/*/*/*.json")) + list(out.glob("classify/*/*.json")):
        try:
            total += json.loads(path.read_text(encoding="utf-8")).get("cost_usd") or 0
        except (ValueError, OSError):
            pass
    return total


def worst_case(model: str, max_tokens: int = MAX_TOKENS) -> float:
    """The most `call` can cost: every request it can send, each billed in full. A request that
    timed out can still be billed, and it leaves no cost in the record."""
    price_in, price_out = MODELS[model]
    return ASKS * SENDS_PER_ASK * (INPUT_TOKENS_BOUND * price_in + max_tokens * price_out) / 1e6


_guards: dict[tuple[str, str], SpendGuard] = {}


def _guard(key: str, out: Path) -> SpendGuard:
    return _guards.setdefault((key, str(out)), SpendGuard(
        SPEND_LIMIT_USD, lambda: max(key_usage(key) - USAGE_AT_START, recorded_cost(out))))


def may_spend(key: str, out: Path, model: str, max_tokens: int = MAX_TOKENS,
              reserve: bool = False) -> tuple[bool, str, int | None]:
    """Whether one more call of `model` fits in the limit, the line that says why not, and with
    `reserve` the id that holds the call's worst cost until `release` (i5_spend_guard)."""
    return _guard(key, out).ask(worst_case(model, max_tokens), model, reserve)


def release(key: str, out: Path, reservation: int | None) -> None:
    _guard(key, out).release(reservation)


def cmd_spend(args) -> int:
    key = secret("OPENROUTER_API_KEY")
    usage = key_usage(key)
    print(f"key usage ${usage:.4f}; since the start of this work ${usage - USAGE_AT_START:.4f} of ${SPEND_LIMIT_USD}; "
          f"recorded under {args.out.name}: ${recorded_cost(args.out):.4f}; CLOVA calls {clova_calls(args.out)}")
    for folder in sorted(list(args.out.glob("extract/*/*")) + list(args.out.glob("classify/*"))):
        costs = [json.loads(p.read_text(encoding="utf-8")).get("cost_usd") or 0 for p in folder.glob("*.json")]
        print(f"  {folder.relative_to(args.out).as_posix()}: {len(costs)} records, ${sum(costs):.4f}")
    return 0


# ---- one call -------------------------------------------------------------------------------

def call(key: str, model: str, body: dict, schema: type[BaseModel], max_tokens: int) -> dict:
    """One answer in the schema, asked for at most twice. The cost is every attempt's."""
    settings = openrouter.OpenRouterSettings(api_key=key, model=model, reasoning_effort=REASONING,
                                             max_tokens=max_tokens, max_attempts=SENDS_PER_ASK)
    record = {"attempts": 0, "cost_usd": 0.0, "failures": [], "parsed": None}
    for attempt in range(1, ASKS + 1):
        try:
            result = openrouter.call_with_retries(settings, body)
        except ModelCallError as error:
            record["failures"].append({"attempt": attempt, "kind": "transport", "detail": str(error).replace(key, "***")[:300]})
            record["attempts"] += getattr(error, "attempts", 1)
            continue
        got = openrouter.answer(result.data)
        record["attempts"] += result.attempts
        record["cost_usd"] += got["costUsd"] or 0
        usage = {"latency_ms": result.latency_ms, "input_tokens": got["inputTokens"], "output_tokens": got["outputTokens"],
                 "thought_tokens": got["thoughtTokens"], "provider": got["provider"], "answered_model": got["model"],
                 "generation_id": got["generationId"], "finish_reason": got["finishReason"], "call_cost_usd": got["costUsd"]}
        try:
            if got["finishReason"] != "stop":
                raise ValueError(f"finish_reason {got['finishReason']}")
            parsed = schema.model_validate_json(got["text"]).model_dump()
        except (ValidationError, ValueError) as error:
            record["failures"].append({"attempt": attempt, "kind": "format", "detail": str(error)[:300],
                                       "raw_text": got["text"][:2000], **usage})
            continue
        record.update(usage, parsed=parsed, raw_text=got["text"])
        break
    record["cost_usd"] = round(record["cost_usd"], 6)
    return record


def run_jobs(jobs: list, worker, workers: int) -> int:
    """Run `worker(job)` over the jobs; a worker returns False to stop the rest. Returns the exit code."""
    stop = threading.Event()

    def guarded(job):
        if stop.is_set():
            return None
        ok = worker(job)
        if ok is False:
            stop.set()
        return ok

    with ThreadPoolExecutor(max_workers=workers) as pool:
        results = list(pool.map(guarded, jobs))
    return 1 if stop.is_set() or any(r is None for r in results) else 0


def cmd_extract(args) -> int:
    prompt_path, schema = PROMPTS[args.prompt]
    prompt = read_lf(prompt_path)
    root = data_dir()
    chosen = [p for p in photos(args.photos) if not args.only or p["stem"] in args.only]
    folder = args.out / "extract" / args.prompt / args.model.replace("/", "__")
    jobs = [(p, run, folder / f"{p['stem']}_r{run}.json") for run in args.runs for p in chosen]
    jobs = [j for j in jobs if not j[2].exists()]
    missing = [p["stem"] for p in chosen if not cache_path(root, p).exists()]
    print(f"{args.prompt} ({sha256(prompt.encode('utf-8'))[:12]}) {args.model}: photos {len(chosen)}, runs {args.runs}, "
          f"calls to make {len(jobs)}; one call costs at most ${worst_case(args.model):.2f}; photos without OCR cache {missing}")
    if args.check or missing:
        return 1 if missing else 0
    key = secret("OPENROUTER_API_KEY")
    folder.mkdir(parents=True, exist_ok=True)

    def worker(job) -> bool:
        photo, run, target = job
        ok, why, reservation = may_spend(key, args.out, args.model, reserve=True)
        if not ok:
            print(f"stopped before {photo['stem']} r{run}: {why}", flush=True)
            return False
        try:
            return extract_one(photo, run, target)
        finally:
            release(key, args.out, reservation)

    def extract_one(photo, run, target) -> bool:
        sent = inputs(photo, root)
        body = openrouter.build_body(
            openrouter.OpenRouterSettings(api_key=key, model=args.model, reasoning_effort=REASONING, max_tokens=MAX_TOKENS),
            prompt, user_text(sent["table"]), sent["image"], sent["mime"], schema.model_json_schema())
        started = datetime.now(timezone.utc).isoformat()
        t0 = time.perf_counter()
        record = call(key, args.model, body, schema, MAX_TOKENS)
        parsed = record.pop("parsed")
        record = {"photo_id": photo["photo_id"], "stem": photo["stem"], "set": photo["set"], "run": run,
                  "model": args.model, "prompt": args.prompt, "prompt_file": prompt_path.relative_to(REPO_ROOT).as_posix(),
                  "prompt_sha256": sha256(prompt.encode("utf-8")), "reasoning": REASONING, "max_tokens": MAX_TOKENS,
                  "image_sha256": sent["image_sha256"], "ocr_lines_sent": len(sent["table"]), "started_at": started,
                  "wall_ms": round((time.perf_counter() - t0) * 1000), **record,
                  "items": None if parsed is None else parsed["items"]}
        if parsed is None and all(f["kind"] == "transport" for f in record["failures"]):
            print(f"{photo['stem']} r{run}: no answer ({record['failures'][-1]['detail'][:160]}); not recorded", flush=True)
            return True  # the call stays to do; other photos go on
        target.write_bytes(json.dumps(record, ensure_ascii=False, indent=1).encode("utf-8"))
        rows = "FAILED" if parsed is None else len(parsed["items"])
        print(f"{photo['stem']} r{run}: rows {rows}, {(record.get('latency_ms') or 0) / 1000:.1f}s, out {record.get('output_tokens')} "
              f"(thought {record.get('thought_tokens')}), ${record['cost_usd']:.4f}, attempts {record['attempts']}", flush=True)
        return True

    code = run_jobs(jobs, worker, args.workers)
    left = sum(not j[2].exists() for j in jobs)
    print(f"done; calls left {left}; {may_spend(key, args.out, args.model)[1]}")
    return code or (1 if left else 0)


# ---- B2: classify recorded lines without the photo ------------------------------------------

def line_groups(items: list[dict]) -> list[dict]:
    """Rows of a recorded answer -> lines (rows of one name and the same OCR name lines are one line)."""
    lines: list[dict] = []
    for row in items:
        key = (row["raw_name"], tuple(row["source_lines"]["name"]))
        line = next((x for x in lines if x["key"] == key), None)
        if line is None:
            lines.append({"key": key, "raw_name": row["raw_name"], "name_lines": row["source_lines"]["name"],
                          "old_category": row.get("category"), "rows": [row]})
        else:
            line["rows"].append(row)
    return lines


def b2_user_text(table: list[dict], lines: list[dict]) -> str:
    from app.extraction.clova import format_lines
    listed = "\n".join(f"{n} | {line['raw_name']} | {','.join(line['name_lines']) or '-'}" for n, line in enumerate(lines, start=1))
    return (f"메뉴판의 OCR 줄 목록과, 거기서 뽑은 항목 목록이다. 규칙에 따라 항목마다 종류를 적어.\n\n"
            f"<ocr_lines>\n{format_lines(table)}\n</ocr_lines>\n\n<items>\n번호 | 이름 | 이름의 OCR 줄\n{listed}\n</items>")


def cmd_classify(args) -> int:
    prompt = read_lf(B2_PROMPT)
    root = data_dir()
    source = args.out / "extract" / args.from_prompt / args.from_model.replace("/", "__")
    folder = args.out / "classify" / f"{args.from_prompt}__{B2_MODEL.replace('/', '__')}"
    jobs = []
    for photo in photos(args.photos):
        record_path = source / f"{photo['stem']}_r1.json"
        target = folder / f"{photo['stem']}_r1.json"
        if not record_path.exists():
            continue
        if not target.exists():
            jobs.append((photo, record_path, target))
        elif json.loads(target.read_text(encoding="utf-8")).get("source_record", record_path.relative_to(args.out).as_posix())                 != record_path.relative_to(args.out).as_posix():
            # the folder name has no source model: lines of another model would be scored with these answers
            raise SystemExit(f"{target.relative_to(args.out).as_posix()} classifies the lines of another model; "
                             f"use another --out for {args.from_model}")
    print(f"B2 {B2_MODEL} on the lines of {source.relative_to(args.out).as_posix()}: calls to make {len(jobs)}; "
          f"one call costs at most ${worst_case(B2_MODEL, 16000):.2f}")
    if args.check:
        return 0
    key = secret("OPENROUTER_API_KEY")
    folder.mkdir(parents=True, exist_ok=True)

    def worker(job) -> bool:
        photo, record_path, target = job
        items = json.loads(record_path.read_text(encoding="utf-8"))["items"]
        if not items:
            target.write_bytes(json.dumps({"photo_id": photo["photo_id"], "stem": photo["stem"], "lines": [], "kinds": [],
                                           "cost_usd": 0, "note": "no lines to classify"}, ensure_ascii=False).encode("utf-8"))
            return True
        ok, why, reservation = may_spend(key, args.out, B2_MODEL, 16000, reserve=True)
        if not ok:
            print(f"stopped before {photo['stem']}: {why}", flush=True)
            return False
        try:
            return classify_one(photo, record_path, target, items)
        finally:
            release(key, args.out, reservation)

    def classify_one(photo, record_path, target, items) -> bool:
        lines = line_groups(items)
        table = inputs(photo, root)["table"]
        body = {
            "model": B2_MODEL,
            "messages": [{"role": "system", "content": prompt}, {"role": "user", "content": b2_user_text(table, lines)}],
            "response_format": {"type": "json_schema", "json_schema": {
                "name": "line_kinds", "strict": True, "schema": openrouter.strict_schema(LineKinds.model_json_schema())}},
            "reasoning": {"effort": REASONING}, "max_tokens": 16000,
            "provider": {"data_collection": "deny", "require_parameters": True}, "usage": {"include": True},
        }
        record = call(key, B2_MODEL, body, line_kinds_for(len(lines)), 16000)
        parsed = record.pop("parsed")
        if parsed is None and all(f["kind"] == "transport" for f in record["failures"]):
            print(f"{photo['stem']}: no answer; not recorded", flush=True)
            return True
        record = {"photo_id": photo["photo_id"], "stem": photo["stem"], "set": photo["set"], "model": B2_MODEL,
                  "prompt_sha256": sha256(prompt.encode("utf-8")), "source_record": record_path.relative_to(args.out).as_posix(),
                  "lines": [{k: line[k] for k in ("raw_name", "name_lines", "old_category")} for line in lines],
                  "kinds": None if parsed is None else parsed["lines"], **record}
        target.write_bytes(json.dumps(record, ensure_ascii=False, indent=1).encode("utf-8"))
        print(f"{photo['stem']}: lines {len(lines)}, answered {None if parsed is None else len(parsed['lines'])}, "
              f"{(record.get('latency_ms') or 0) / 1000:.1f}s, ${record['cost_usd']:.4f}", flush=True)
        return True

    return run_jobs(jobs, worker, args.workers)


def cmd_records(args) -> int:
    """Kept extraction records -> replay records for ai/regression (regression.py reads `raw_text`,
    `prompt_version` and `ocr_lines`). No call: the OCR lines are read again from the CLOVA cache."""
    from app.extraction import routed
    root = data_dir()
    source = args.out / "extract" / args.prompt / args.model.replace("/", "__")
    args.to.mkdir(parents=True, exist_ok=True)
    for photo in photos(args.photos):
        sent = inputs(photo, root)
        for path in sorted(source.glob(f"{photo['stem']}_r*.json")):
            kept = json.loads(path.read_text(encoding="utf-8"))
            if kept["image_sha256"] != sent["image_sha256"] or kept["ocr_lines_sent"] != len(sent["table"]):
                raise SystemExit(f"{path.name}: the record was not made from this photo and OCR cache")
            record = {"condition": "hybrid", "photo_id": kept["photo_id"], "source_image": photo["file"],
                      "run": kept["run"], "model": kept["model"], "reasoning": kept["reasoning"],
                      "prompt_version": routed.PROMPTS[args.prompt][0], "prompt_sha256": kept["prompt_sha256"],
                      "prepared_sha256": kept["image_sha256"], "started_at": kept["started_at"],
                      "from_record": path.resolve().relative_to(REPO_ROOT).as_posix(),
                      "raw_text": kept["raw_text"], "ocr_lines": sent["table"]}
            (args.to / path.name).write_bytes(json.dumps(record, ensure_ascii=False, indent=1).encode("utf-8"))
            print(f"{path.name}: written to {args.to.as_posix()}")
    return 0


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--out", type=Path, default=OUT)
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("ocr")
    p.add_argument("--photos", choices=("alpha", "e2"), required=True)
    p.add_argument("--check", action="store_true")
    p.set_defaults(fn=cmd_ocr)
    p = sub.add_parser("extract")
    p.add_argument("--prompt", choices=sorted(PROMPTS), required=True)
    p.add_argument("--model", choices=sorted(MODELS), required=True)
    p.add_argument("--photos", choices=("e1", "alpha", "e2", "all"), default="all")
    p.add_argument("--only", nargs="+", metavar="STEM")
    p.add_argument("--runs", type=int, nargs="+", default=[1])
    p.add_argument("--workers", type=int, default=3)
    p.add_argument("--check", action="store_true", help="count the calls; no API call")
    p.set_defaults(fn=cmd_extract)
    p = sub.add_parser("classify")
    p.add_argument("--from-prompt", default="v2.1")
    p.add_argument("--from-model", default="google/gemini-3.8-flash")
    p.add_argument("--photos", choices=("e1", "alpha", "e2", "all"), default="all")
    p.add_argument("--workers", type=int, default=3)
    p.add_argument("--check", action="store_true")
    p.set_defaults(fn=cmd_classify)
    p = sub.add_parser("spend")
    p.set_defaults(fn=cmd_spend)
    p = sub.add_parser("records")
    p.add_argument("--prompt", choices=("v2.1", "v2.2"), required=True)  # the prompts the server has
    p.add_argument("--model", choices=sorted(MODELS), required=True)
    p.add_argument("--photos", choices=("alpha",), default="alpha")
    p.add_argument("--to", type=Path, required=True)
    p.set_defaults(fn=cmd_records)
    args = ap.parse_args(argv)
    return args.fn(args)


if __name__ == "__main__":
    raise SystemExit(main())
