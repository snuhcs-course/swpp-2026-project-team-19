"""I5 category experiments: score the recorded answers of i5_category_run.py. No API call.

    python ai/eval/i5_category_score.py                      # every method that has records
    python ai/eval/i5_category_score.py --json summary.json --markdown tables.md

Gold lines of a photo (one per printed line):
  E1  whisky lines: the label rows whose match gold is not non_whisky (eval/labels_*.json)
      other lines:  eval/labels_e1_kinds_v1_DRAFT.json (category, subtype, evidence, base, glass)
  E2  every line:   eval/labels_e2_v1_DRAFT.json

Output lines of a method (rows of one name and the same OCR name lines are one line):
  B1 <prompt> <model>   the recorded answer of the extraction prompt (v2.2, v2.2-c2), kinds as the model wrote them
  v2.1 <model>          the recorded v2.1 answer; its 4 categories are mapped (whisky, cocktail, food; other -> unknown/other)
  B2                    the v2.1 lines with the kinds flash-lite gave them without the photo
  B3                    the v2.1 lines with the kind the brand dictionary gives the name; the mapped v2.1 kind when it has none
  B1+B3 <model>         the v2.2 lines; the dictionary's kind replaces the model's when the name is in the dictionary

Gold and output lines are paired once per photo by name (score.match_photo: strict, then lenient,
units ignored; among equal names the pair with the same first price first), then the lines left
over are paired when one name contains the other or they differ by a few characters
(i5_model_ladder.related_name). From the pairs:

  whisky dropped     gold whisky lines whose output line is not category whisky (must be 0)
  whisky unpaired    gold whisky lines with no output line (an extraction miss, not a kind error)
  inflow             gold non-whisky lines whose output line is category whisky
  category accuracy  over the paired gold non-whisky lines, and per gold category
  subtype accuracy   the same, split by the label's evidence (section title / name only)
  base               gold cocktails with a written base: the output base is the label's (or in base_accept);
                     gold cocktails with only an inferred base: the same against base_gold_inferred;
                     made up: the output has a base where the label has neither;
                     not written: the output has a base where the label has no written one (C1 asks for null)
  glass              gold cocktails with a glass: the output glass is the label's (or in glass_accept)
  price cells        E1 whisky rows against the whisky labels (i5_model_ladder.score_rows), as the 11/21-11/25 reports
  cost, latency      per photo, from the records
"""

from __future__ import annotations

import argparse
import json
import statistics
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
for _p in ("ai/regression", "ai/eval", "ai/extract", "backend"):
    sys.path.insert(0, str(REPO_ROOT / _p))

import i5_category_labels as labels_mod  # noqa: E402
import score  # noqa: E402

OUT = REPO_ROOT / "ai" / "runs" / "2026-12-02_i5_category_experiments"
E1_KINDS = REPO_ROOT / "eval" / "labels_e1_kinds_v1_DRAFT.json"
E2_LABELS = REPO_ROOT / "eval" / "labels_e2_v1_DRAFT.json"
V21_KIND = {"whisky": ("whisky", "whisky"), "cocktail": ("cocktail", "cocktail"), "food": ("food", "food"),
            "other": ("unknown", "other")}
SCALES = (10, 100, 1000, 0.1, 0.01, 0.001)


# ---- gold -----------------------------------------------------------------------------------

def gold_photos() -> dict[str, dict]:
    """photo_id -> {"set", "stem", "lines": gold lines, "whisky_rows": label rows for the price score (E1)}."""
    out: dict[str, dict] = {}
    kinds = {p["photo_id"]: p["lines"] for p in json.loads(E1_KINDS.read_text(encoding="utf-8"))["photos"]}
    for photo in labels_mod.e1_photos():
        rows = labels_mod.label_rows(photo)
        whisky_rows = [r for r in rows if r["gold"] != "non_whisky"]
        lines = [{"raw_name": line["raw_name"], "options": line["options"], "category": "whisky", "subtype": "whisky",
                  "evidence": None, "base": None, "base_gold_inferred": None, "glass": None}
                 for line in labels_mod.lines_of(whisky_rows)]
        lines += [dict(line) for line in kinds.get(photo["photo_id"], [])]
        out[photo["photo_id"]] = {"set": "e1", "stem": Path(photo["file"]).stem, "lines": lines,
                                  "whisky_rows": whisky_rows, "label_set": photo["label_set"]}
    if E2_LABELS.exists():
        for photo in json.loads(E2_LABELS.read_text(encoding="utf-8"))["photos"]:
            lines = [{**line, "options": [{"unit": None, "pour_ml": None, "price_krw": p} for p in line.get("prices") or []]}
                     for line in photo["lines"]]
            out[photo["photo_id"]] = {"set": "e2", "stem": Path(photo["file"]).stem, "lines": lines, "whisky_rows": None,
                                      "group": photo.get("group")}
    return out


# ---- output lines ---------------------------------------------------------------------------

def out_lines(items: list[dict]) -> list[dict]:
    """Rows of a recorded answer -> lines, with the kind fields of the first row."""
    lines: list[dict] = []
    for row in items:
        key = (row["raw_name"], tuple(row["source_lines"]["name"]))
        line = next((x for x in lines if x["key"] == key), None)
        if line is None:
            category, subtype = (row["category"], row["subtype"]) if "subtype" in row else V21_KIND[row["category"]]
            line = {"key": key, "raw_name": row["raw_name"], "category": category, "subtype": subtype,
                    "base": row.get("base"), "base_source": row.get("base_source"), "glass": row.get("glass"), "rows": []}
            lines.append(line)
        line["rows"].append(row)
    return lines


def record(folder: Path, stem: str, run: int = 1) -> dict | None:
    path = folder / f"{stem}_r{run}.json"
    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else None


def extract_folder(out: Path, prompt: str, model: str) -> Path:
    return out / "extract" / prompt / model.replace("/", "__")


def with_dictionary(lines: list[dict], only_missing: bool) -> list[dict]:
    """The dictionary's kind on each line. `only_missing` is not used: the dictionary wins when it knows the name."""
    import i5_kind_dictionary as dictionary
    out = []
    for line in lines:
        hit = dictionary.lookup(line["raw_name"])
        if hit:
            line = {**line, "category": hit["category"], "subtype": hit["subtype"], "dictionary": hit["matched"]}
            if hit["subtype"] != "cocktail":
                line.update(base=None, base_source=None, glass=None)
        out.append(line)
    return out


def method_lines(out: Path, method: dict, stem: str, run: int) -> tuple[list[dict] | None, dict | None]:
    """(output lines, the record that carries cost and latency) of a method for one photo; (None, None) without a record."""
    kind = method["kind"]
    if kind in ("extract", "b3", "b1+b3"):
        rec = record(extract_folder(out, method["prompt"], method["model"]), stem, run)
        if rec is None:
            return None, None
        if rec["items"] is None:
            return [], rec
        lines = out_lines(rec["items"])
        if kind != "extract":
            lines = with_dictionary(lines, False)
        return lines, rec if kind == "extract" else {**rec, "cost_usd": 0 if kind == "b3" else rec["cost_usd"]}
    if kind == "b2":
        rec = record(out / "classify" / method["folder"], stem, 1)
        source = record(extract_folder(out, method["prompt"], method["model"]), stem, 1)
        if rec is None or source is None:
            return None, None
        made_from = rec.get("source_record")  # absent in a record of a photo without lines
        if made_from and Path(made_from).parent != extract_folder(out, method["prompt"], method["model"]).relative_to(out):
            return None, None  # the answers are for another model's lines
        if source["items"] is None:
            return [], rec
        lines = out_lines(source["items"])
        kinds = {k["index"]: k for k in rec.get("kinds") or []}
        out_l = []
        for n, line in enumerate(lines, start=1):
            k = kinds.get(n)
            if k is None:  # the classifier left the line out: it keeps the mapped v2.1 kind
                out_l.append({**line, "b2_missing": True})
            else:
                out_l.append({**line, **{f: k[f] for f in ("category", "subtype", "base", "base_source", "glass")}})
        return out_l, rec
    raise ValueError(kind)


# ---- pairing --------------------------------------------------------------------------------

def first_price(options: list[dict]) -> int | None:
    return next((o["price_krw"] for o in options if o.get("price_krw") is not None), None)


def pair_lines(gold: list[dict], out: list[dict]) -> tuple[list[tuple[int, int]], list[int], list[int]]:
    import i5_model_ladder as ladder
    g_rows = [{"raw_name": g["raw_name"], "unit": None, "price_krw": first_price(g["options"])} for g in gold]
    o_rows = [{"raw_name": o["raw_name"], "unit": None,
               "price_krw": next((r["price_krw"] for r in o["rows"] if r["price_krw"] is not None), None)} for o in out]
    pairs, g_left, o_left = score.match_photo(g_rows, o_rows, lenient=True, use_unit=False)
    pairs = [(gi, oi) for gi, oi, _ in pairs]
    free = set(o_left)
    left = []
    for gi in sorted(g_left):
        same = [oi for oi in sorted(free) if ladder.related_name(gold[gi]["raw_name"], out[oi]["raw_name"])]
        best = next((oi for oi in same if o_rows[oi]["price_krw"] == g_rows[gi]["price_krw"]), same[0] if same else None)
        if best is None:
            left.append(gi)
        else:
            free.discard(best)
            pairs.append((gi, best))
    return pairs, left, sorted(free)


# ---- scoring --------------------------------------------------------------------------------

def blank() -> dict:
    return {"photos": 0, "failed": 0, "gold_whisky": 0, "whisky_paired": 0, "whisky_dropped": 0, "whisky_unpaired": 0,
            "gold_other": 0, "other_paired": 0, "other_unpaired": 0, "inflow": 0,
            "category_ok": 0, "subtype_ok": 0, "by_category": {}, "by_evidence": {"section": [0, 0], "name": [0, 0]},
            "cocktails": 0, "base_written": [0, 0], "base_inferred": [0, 0], "base_none": 0, "base_made_up": 0,
            "base_not_written": 0, "base_not_written_right": 0, "inferred_marked_written": 0,
            "glass": [0, 0], "glass_none": 0, "glass_made_up": 0, "extra_lines": 0,
            "cost": 0.0, "latency": [], "dropped_lines": [], "inflow_lines": [], "wrong_lines": [], "base_lines": [],
            "price": {"cells": 0, "ok": 0, "wrong": 0, "missing": 0, "name_only": 0, "extra": 0}}


def score_photo(total: dict, photo_id: str, gold: dict, lines: list[dict], rec: dict | None) -> None:
    import i5_model_ladder as ladder
    total["photos"] += 1
    if rec is not None:
        total["cost"] += rec.get("cost_usd") or 0
        if rec.get("latency_ms"):
            total["latency"].append(rec["latency_ms"] / 1000)
        if rec.get("items", True) is None or rec.get("kinds", True) is None:
            total["failed"] += 1
    pairs, g_left, o_left = pair_lines(gold["lines"], lines)
    total["extra_lines"] += len(o_left)
    for gi in g_left:
        total["whisky_unpaired" if gold["lines"][gi]["category"] == "whisky" else "other_unpaired"] += 1
    total["gold_whisky"] += sum(g["category"] == "whisky" for g in gold["lines"])
    total["gold_other"] += sum(g["category"] != "whisky" for g in gold["lines"])
    for gi, oi in pairs:
        g, o = gold["lines"][gi], lines[oi]
        where = {"photo": photo_id, "line": g["raw_name"], "output": o["raw_name"]}
        if g["category"] == "whisky":
            total["whisky_paired"] += 1
            if o["category"] != "whisky":
                total["whisky_dropped"] += 1
                total["dropped_lines"].append({**where, "got": f"{o['category']}/{o['subtype']}"})
            continue
        total["other_paired"] += 1
        cat = total["by_category"].setdefault(g["category"], {"n": 0, "category_ok": 0, "subtype_ok": 0})
        cat["n"] += 1
        if o["category"] == "whisky":
            total["inflow"] += 1
            total["inflow_lines"].append({**where, "gold": f"{g['category']}/{g['subtype']}"})
        ok_c, ok_s = o["category"] == g["category"], o["subtype"] == g["subtype"]
        total["category_ok"] += ok_c
        total["subtype_ok"] += ok_s
        cat["category_ok"] += ok_c
        cat["subtype_ok"] += ok_s
        if g.get("evidence") in total["by_evidence"]:
            total["by_evidence"][g["evidence"]][0] += ok_s
            total["by_evidence"][g["evidence"]][1] += 1
        if not (ok_c and ok_s) and o["category"] != "whisky":
            total["wrong_lines"].append({**where, "gold": f"{g['category']}/{g['subtype']}",
                                         "got": f"{o['category']}/{o['subtype']}", "evidence": g.get("evidence")})
        if g["subtype"] != "cocktail":
            continue
        total["cocktails"] += 1
        got = o.get("base") if o["subtype"] == "cocktail" else None
        if g.get("base"):
            accept = {g["base"], *(g.get("base_accept") or [])}
            total["base_written"][1] += 1
            total["base_written"][0] += got in accept
            if got not in accept:
                total["base_lines"].append({**where, "kind": "written", "gold": g["base"], "got": got})
        else:
            if got is not None:
                total["base_not_written"] += 1
            if g.get("base_gold_inferred"):
                accept = {g["base_gold_inferred"], *(g.get("base_accept") or [])}
                total["base_inferred"][1] += 1
                total["base_inferred"][0] += got in accept
                total["base_not_written_right"] += got in accept
                total["inferred_marked_written"] += got is not None and o.get("base_source") == "written"
                if got is not None and got not in accept:
                    total["base_lines"].append({**where, "kind": "inferred", "gold": g["base_gold_inferred"], "got": got})
            else:
                total["base_none"] += 1
                if got is not None:
                    total["base_made_up"] += 1
                    total["base_lines"].append({**where, "kind": "made up", "gold": None, "got": got})
        glass = o.get("glass") if o["subtype"] == "cocktail" else None
        if g.get("glass"):
            total["glass"][1] += 1
            total["glass"][0] += glass in {g["glass"], *(g.get("glass_accept") or [])}
        else:
            total["glass_none"] += 1
            total["glass_made_up"] += glass is not None
    if gold["whisky_rows"] is not None:
        rows = [{k: r[k] for k in ("raw_name", "price_krw", "pour_ml", "unit")} for line in lines if line["category"] == "whisky"
                for r in line["rows"]]
        s = ladder.score_rows(gold["whisky_rows"], rows)
        for key in total["price"]:
            total["price"][key] += s[key]


def percentile95(values: list[float]) -> float:
    ordered = sorted(values)
    return ordered[int(0.95 * (len(ordered) - 1))]


def finish(total: dict) -> dict:
    def ratio(a: int, b: int) -> float | None:
        return round(a / b, 4) if b else None
    latency = total.pop("latency")
    total["rates"] = {
        "category": ratio(total["category_ok"], total["other_paired"]),
        "subtype": ratio(total["subtype_ok"], total["other_paired"]),
        "subtype_section": ratio(*total["by_evidence"]["section"]), "subtype_name": ratio(*total["by_evidence"]["name"]),
        "base_written": ratio(*total["base_written"]), "base_inferred": ratio(*total["base_inferred"]),
        "base_made_up": ratio(total["base_made_up"], total["base_none"]),
        "base_not_written": ratio(total["base_not_written"], total["cocktails"] - total["base_written"][1]),
        "glass": ratio(*total["glass"]), "price_ok": ratio(total["price"]["ok"], total["price"]["cells"]),
        "cost_per_photo": ratio(total["cost"], total["photos"]),
        "latency_median": round(statistics.median(latency), 1) if latency else None,
        "latency_p95": round(percentile95(latency), 1) if latency else None,
    }
    total["cost"] = round(total["cost"], 4)
    return total


def methods(out: Path) -> list[dict]:
    found = []
    for folder in sorted(out.glob("extract/*/*")):
        prompt, model = folder.parent.name, folder.name.replace("__", "/")
        runs = sorted({int(p.stem.rsplit("_r", 1)[1]) for p in folder.glob("*_r*.json")})
        if prompt == "v2.1":
            found.append({"name": f"v2.1 {model}", "kind": "extract", "prompt": prompt, "model": model, "runs": runs})
            found.append({"name": f"B3 사전만 (v2.1 {model} 줄)", "kind": "b3", "prompt": prompt, "model": model, "runs": [1]})
            for b2 in sorted(out.glob(f"classify/{prompt}__*")):
                found.append({"name": f"B2 {b2.name.split('__', 1)[1].replace('__', '/')} (v2.1 {model} 줄, 사진 없음)",
                              "kind": "b2", "prompt": prompt, "model": model, "folder": b2.name, "runs": [1]})
        else:
            label = "B1" if prompt == "v2.2" else "C2"
            found.append({"name": f"{label} {prompt} {model}", "kind": "extract", "prompt": prompt, "model": model, "runs": runs})
            if prompt == "v2.2":
                found.append({"name": f"B1+B3 {model}", "kind": "b1+b3", "prompt": prompt, "model": model, "runs": [1]})
    return found


def score_all(out: Path) -> dict:
    gold = gold_photos()
    summary = {"gold": {"photos": len(gold), "e1": sum(g["set"] == "e1" for g in gold.values()),
                        "e2": sum(g["set"] == "e2" for g in gold.values()),
                        "whisky_lines": sum(x["category"] == "whisky" for g in gold.values() for x in g["lines"]),
                        "other_lines": sum(x["category"] != "whisky" for g in gold.values() for x in g["lines"])},
               "methods": []}
    try:
        import i5_kind_dictionary  # noqa: F401
        has_dictionary = True
    except ImportError:
        has_dictionary = False
    for method in methods(out):
        if method["kind"] in ("b3", "b1+b3") and not has_dictionary:
            continue
        entry = {"name": method["name"], "kind": method["kind"], "prompt": method["prompt"], "model": method["model"], "runs": {}}
        for run in method["runs"]:
            totals = {"all": blank(), "e1": blank(), "e2": blank()}
            for photo_id, g in gold.items():
                lines, rec = method_lines(out, method, g["stem"], run)
                if lines is None:
                    continue
                for key in ("all", g["set"]):
                    score_photo(totals[key], photo_id, g, lines, rec)
            if totals["all"]["photos"]:
                entry["runs"][str(run)] = {key: finish(value) for key, value in totals.items()}
        if entry["runs"]:
            summary["methods"].append(entry)
    return summary


def pct(value: float | None) -> str:
    return "–" if value is None else f"{value * 100:.1f}%"


def markdown(summary: dict, which: str = "all") -> str:
    lines = [f"### 범위: {which} (정답 사진 {summary['gold'][which] if which != 'all' else summary['gold']['photos']}장)\n",
             "| 방식 | 회차 | 사진 | 위스키 빠짐 | 위스키 못 찾음 | 위스키로 유입 | 대분류 | 세부 | 세부(소제목) | 세부(이름뿐) | 적힌 기주 | 추론 기주 | 지어냄 | 안 적혔는데 값 | 잔 | 위스키 가격 칸 | 장당 $ | 지연 중앙/p95 |",
             "|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|"]
    for method in summary["methods"]:
        for run, totals in method["runs"].items():
            t = totals[which]
            if not t["photos"]:
                continue
            r = t["rates"]
            frac = lambda pair: f"{pair[0]}/{pair[1]}"  # noqa: E731
            lines.append(
                f"| {method['name']} | r{run} | {t['photos']}{' (실패 ' + str(t['failed']) + ')' if t['failed'] else ''} | "
                f"{t['whisky_dropped']}/{t['whisky_paired']} | {t['whisky_unpaired']} | {t['inflow']}/{t['other_paired']} | "
                f"{pct(r['category'])} ({t['category_ok']}/{t['other_paired']}) | {pct(r['subtype'])} | "
                f"{pct(r['subtype_section'])} ({frac(t['by_evidence']['section'])}) | {pct(r['subtype_name'])} ({frac(t['by_evidence']['name'])}) | "
                f"{pct(r['base_written'])} ({frac(t['base_written'])}) | {pct(r['base_inferred'])} ({frac(t['base_inferred'])}) | "
                f"{pct(r['base_made_up'])} ({t['base_made_up']}/{t['base_none']}) | {t['base_not_written']}/{t['cocktails'] - t['base_written'][1]} | "
                f"{pct(r['glass'])} ({frac(t['glass'])}) | {t['price']['ok']}/{t['price']['cells']} (틀림 {t['price']['wrong']}, 누락 {t['price']['missing']}) | "
                f"{'–' if r['cost_per_photo'] is None else format(r['cost_per_photo'], '.4f')} | {r['latency_median']}/{r['latency_p95']}초 |")
    return "\n".join(lines) + "\n"


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--out", type=Path, default=OUT)
    ap.add_argument("--json", type=Path)
    ap.add_argument("--markdown", type=Path)
    args = ap.parse_args(argv)
    summary = score_all(args.out)
    text = "\n".join(markdown(summary, which) for which in ("all", "e1", "e2"))
    print(json.dumps(summary["gold"], ensure_ascii=False))
    print(text)
    if args.json:
        args.json.write_bytes(json.dumps(summary, ensure_ascii=False, indent=1).encode("utf-8"))
    if args.markdown:
        args.markdown.write_bytes(text.encode("utf-8"))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
