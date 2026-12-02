"""I5 category experiments: the label files for kind (category, subtype), cocktail base and glass.

    python ai/eval/i5_category_labels.py e1-tasks --out <dir>      # lines of the 52 E1 photos to label
    python ai/eval/i5_category_labels.py compare A.json B.json     # where two labelers differ
    python ai/eval/i5_category_labels.py check <labels.json>       # field values are in the vocabularies

E1 is the 52 photos already labeled for whisky: the 15 regression photos, 007_bokchun_02,
012_beck_04, the 2 alpha photos and the 33 I3 photos. Their non-whisky lines are the label rows
whose match gold is non_whisky plus ai/regression/mixed_lines.json and eval/mixed_lines_i3_v1.json.
`e1-tasks` lists those lines once per printed line (glass and bottle rows of one name are one
line) for the labelers, who add category, subtype, base and glass from the photo.

The vocabularies and rules are in ai/runs/2026-12-02_i5_category_experiments/label_guide.md.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]

CATEGORIES = ("whisky", "spirit", "beer", "wine", "sake", "cocktail", "food", "unknown")
SUBTYPES = ("whisky", "brandy", "cocktail", "beer", "wine", "sake", "gin", "rum", "vodka", "tequila", "food", "other")
BASES = ("whisky", "brandy", "gin", "rum", "vodka", "tequila", "liqueur", "wine", "sake", "beer", "soju", "other")
GLASSES = ("rock", "highball", "martini", "coupe", "margarita", "mule", "wine", "tiki")
EVIDENCE = ("section", "name")
# subtype -> the category it belongs to (None: decided per line, see the guide)
CATEGORY_OF = {"whisky": "whisky", "brandy": "spirit", "gin": "spirit", "rum": "spirit", "vodka": "spirit",
               "tequila": "spirit", "beer": "beer", "wine": "wine", "sake": "sake", "cocktail": "cocktail",
               "food": "food", "other": None}

# label set -> (labels, match gold, photo directory)
E1_SETS = {
    "val_v1_1": ("eval/labels_v1_1.json", "eval/match_gold_v1_1.json", "eval_photos"),
    "test_v1_1": ("eval/labels_heldout_v1_1.json", "eval/match_gold_v1_1.json", "eval_photos_test"),
    "final": ("eval/labels_final_v1.json", "eval/match_gold_final_v1.json", "eval_photos_final"),
    "alpha": ("eval/labels_alpha_v1.json", "eval/match_gold_alpha_v1.json", "eval_photos_alpha"),
    "i3": ("eval/labels_i3_v1.json", "eval/match_gold_i3_v1.json", "eval_photos_i3"),
}
EXTRA = (("007_위스키복춘_02", "val_v1_1", "007_bokchun_02.jpg"), ("012_Beck_04", "test_v1_1", "012_beck_04.jpeg"))
ALPHA = (("022_웹견본_01", "alpha", "022_websample_01.jpg"), ("022_웹견본_02", "alpha", "022_websample_02.jpg"))
MIXED = ("ai/regression/mixed_lines.json", "eval/mixed_lines_i3_v1.json")


def read_json(rel: str | Path):
    return json.loads((REPO_ROOT / rel).read_text(encoding="utf-8"))


def e1_photos() -> list[dict]:
    """The 52 photos: {"photo_id", "label_set", "file", "photo_dir"}, in a fixed order."""
    out = [{"photo_id": p["photo_id"], "label_set": p["label_set"], "file": p["file"]}
           for p in read_json("ai/regression/selection.json")["photos"]]
    seen = {p["photo_id"] for p in out}
    out += [{"photo_id": pid, "label_set": s, "file": f} for pid, s, f in EXTRA + ALPHA if pid not in seen]
    out += [{"photo_id": p["photo_id"], "label_set": "i3", "file": p["file"]}
            for p in read_json("ai/eval/i3_photo_sha256.json")["photos"]]
    for p in out:
        p["photo_dir"] = E1_SETS[p["label_set"]][2]
    return out


def label_rows(photo: dict) -> list[dict]:
    """The whisky-label rows of a photo with their match gold (one row per price option)."""
    labels_file, gold_file, _ = E1_SETS[photo["label_set"]]
    label = next(p for p in read_json(labels_file)["photos"] if p["photo_id"] == photo["photo_id"])
    gold = next(p for p in read_json(gold_file)["photos"] if p["photo_id"] == photo["photo_id"])
    return [{**li, "gold": gi["gold"]} for li, gi in zip(label["items"], gold["items"])]


def mixed_rows(photo_id: str) -> list[dict]:
    rows = []
    for rel in MIXED:
        rows += read_json(rel)["photos"].get(photo_id, [])
    return rows


def lines_of(rows: list[dict]) -> list[dict]:
    """Rows -> printed lines: rows that follow each other with the same name and another option are one line."""
    lines: list[dict] = []
    for row in rows:
        option = {"unit": row["unit"], "pour_ml": row["pour_ml"], "price_krw": row["price_krw"]}
        if lines and lines[-1]["raw_name"] == row["raw_name"] \
                and (option["unit"], option["pour_ml"]) not in {(o["unit"], o["pour_ml"]) for o in lines[-1]["options"]}:
            lines[-1]["options"].append(option)
        else:
            lines.append({"raw_name": row["raw_name"], "options": [option],
                          **{k: row[k] for k in ("source", "old_category") if k in row}})
    return lines


def e1_non_whisky_lines(photo: dict) -> list[dict]:
    rows = [{**r, "source": "labels(non_whisky gold)", "old_category": "other"}
            for r in label_rows(photo) if r["gold"] == "non_whisky"]
    rows += [{**r, "source": "mixed_lines", "old_category": r["category"]} for r in mixed_rows(photo["photo_id"])]
    return lines_of(rows)


def cmd_e1_tasks(args) -> int:
    photos = []
    for photo in e1_photos():
        lines = e1_non_whisky_lines(photo)
        if lines:
            photos.append({"photo_id": photo["photo_id"], "file": f"{photo['photo_dir']}/{photo['file']}",
                           "lines": [{"line_no": n, **line} for n, line in enumerate(lines, start=1)]})
    args.out.mkdir(parents=True, exist_ok=True)
    (args.out / "e1_tasks.json").write_text(json.dumps({"photos": photos}, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print("photos", len(photos), "lines", sum(len(p["lines"]) for p in photos),
          "rows", sum(len(line["options"]) for p in photos for line in p["lines"]))
    return 0


def problems_of(line: dict) -> list[str]:
    out = []
    if line.get("category") not in CATEGORIES:
        out.append(f"category {line.get('category')!r}")
    if line.get("subtype") not in SUBTYPES:
        out.append(f"subtype {line.get('subtype')!r}")
    elif CATEGORY_OF[line["subtype"]] not in (None, line.get("category")):
        out.append(f"subtype {line['subtype']} with category {line.get('category')}")
    if line.get("evidence") not in EVIDENCE:
        out.append(f"evidence {line.get('evidence')!r}")
    for key, vocabulary in (("base", BASES), ("base_gold_inferred", BASES), ("glass", GLASSES)):
        if line.get(key) is not None and line[key] not in vocabulary:
            out.append(f"{key} {line[key]!r}")
    for key, vocabulary in (("base_accept", BASES), ("glass_accept", GLASSES)):
        if any(v not in vocabulary for v in line.get(key) or []):
            out.append(f"{key} {line[key]!r}")
    if line.get("subtype") != "cocktail" and any(line.get(k) for k in ("base", "base_gold_inferred", "glass")):
        out.append("base or glass on a line that is not a cocktail")
    if line.get("base") and line.get("base_gold_inferred"):
        out.append("both base (written) and base_gold_inferred")
    return out


def cmd_check(args) -> int:
    bad = 0
    for photo in json.loads(args.labels.read_text(encoding="utf-8"))["photos"]:
        for line in photo["lines"]:
            for problem in problems_of(line):
                bad += 1
                print(f"{photo['photo_id']} #{line.get('line_no')} {line.get('raw_name')!r}: {problem}")
    print("problems", bad)
    return 1 if bad else 0


COMPARED = ("category", "subtype", "evidence", "base", "base_gold_inferred", "glass")


def cmd_compare(args) -> int:
    """Lines are paired by line_no (E1, the lines are given) or by normalized name (E2, each labeler lists them)."""
    sys.path.insert(0, str(REPO_ROOT / "ai" / "eval"))
    from score import normalize
    a = {p["photo_id"]: p for p in json.loads(args.a.read_text(encoding="utf-8"))["photos"]}
    b = {p["photo_id"]: p for p in json.loads(args.b.read_text(encoding="utf-8"))["photos"]}
    total = same = 0
    diffs = []
    for pid in sorted(set(a) | set(b)):
        la, lb = (a.get(pid) or {"lines": []})["lines"], (b.get(pid) or {"lines": []})["lines"]
        if args.by == "line_no":
            ka = {line["line_no"]: line for line in la}
            kb = {line["line_no"]: line for line in lb}
        else:
            ka, kb = {}, {}
            for target, lines in ((ka, la), (kb, lb)):
                for line in lines:
                    key, n = normalize(line["raw_name"]), 1
                    while (key, n) in target:
                        n += 1
                    target[(key, n)] = line
        for key in sorted(set(ka) | set(kb), key=str):
            x, y = ka.get(key), kb.get(key)
            total += 1
            if x is None or y is None:
                diffs.append({"photo_id": pid, "key": str(key), "only": "A" if y is None else "B",
                              "line": (x or y)["raw_name"], "A": x, "B": y})
                continue
            fields = [f for f in COMPARED if x.get(f) != y.get(f)]
            if fields:
                extra = ("why", "base_text", "raw_name", "base_accept", "glass_accept")
                diffs.append({"photo_id": pid, "key": str(key), "line": x["raw_name"], "fields": fields,
                              "A": {f: x.get(f) for f in COMPARED + extra},
                              "B": {f: y.get(f) for f in COMPARED + extra}})
            else:
                same += 1
    print(f"lines {total}, same on every field {same}, different {len(diffs)}")
    if args.out:
        args.out.write_text(json.dumps(diffs, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    return 0


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("e1-tasks")
    p.add_argument("--out", type=Path, required=True)
    p.set_defaults(fn=cmd_e1_tasks)
    p = sub.add_parser("check")
    p.add_argument("labels", type=Path)
    p.set_defaults(fn=cmd_check)
    p = sub.add_parser("compare")
    p.add_argument("a", type=Path)
    p.add_argument("b", type=Path)
    p.add_argument("--by", choices=("line_no", "name"), default="line_no")
    p.add_argument("--out", type=Path)
    p.set_defaults(fn=cmd_compare)
    args = ap.parse_args(argv)
    return args.fn(args)


if __name__ == "__main__":
    raise SystemExit(main())
