"""30 lines of the E2 draft labels for a person to check against the photos.

    python ai/eval/i5_category_review_sample.py > review_list.md

The lines the labelers were unsure about come first; the rest is a fixed-seed sample spread over
the photos, so the same list comes out every time.
"""
from __future__ import annotations

import json
import random
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
LABELS = REPO_ROOT / "eval" / "labels_e2_v1_DRAFT.json"
COUNT = 30
SEED = 20261202


def sample(photos: list[dict]) -> list[tuple[dict, dict]]:
    every = [(p, line) for p in photos for line in p["lines"]]
    picked = [(p, line) for p, line in every if line.get("name_unsure") or line.get("why")]
    rng = random.Random(SEED)
    rng.shuffle(picked)
    picked = picked[:COUNT // 2]
    rest = [x for x in every if x not in picked]
    rng.shuffle(rest)
    per_photo: dict[str, int] = {}
    for p, line in rest:
        if len(picked) >= COUNT:
            break
        if per_photo.get(p["photo_id"], 0) >= 2:
            continue
        per_photo[p["photo_id"]] = per_photo.get(p["photo_id"], 0) + 1
        picked.append((p, line))
    return sorted(picked, key=lambda x: (x[0]["photo_id"], x[1]["line_no"]))


def main() -> int:
    photos = json.loads(LABELS.read_text(encoding="utf-8"))["photos"]
    print("| # | 사진 | 줄 | 이름 | 가격 | 소제목 | 대분류/세부 | 근거 | 기주(적힘/추론) | 잔 | 메모 | 맞음? |")
    print("|---|---|---|---|---|---|---|---|---|---|---|---|")
    for n, (p, line) in enumerate(sample(photos), 1):
        base = f"{line.get('base') or '–'} / {line.get('base_gold_inferred') or '–'}" if line["subtype"] == "cocktail" else ""
        note = "이름 불확실" if line.get("name_unsure") else (line.get("why") or "")
        prices = ", ".join(str(x) for x in line.get("prices") or [])
        print(f"| {n} | {p['file']} | {line['line_no']} | {line['raw_name']} | {prices} | {line.get('section') or ''} | "
              f"{line['category']}/{line['subtype']} | {line['evidence']} | {base} | {line.get('glass') or ''} | "
              f"{note.replace('|', '/')} | |")
    return 0


if __name__ == "__main__":
    sys.exit(main())
