"""Price guard pre-count (experiment A, 2026-12-02). No API call; the matching code is not changed.

    python ai/eval/i5_price_guard_count.py --md <out.md> [--json <out.json>]

Would a price guard ("this line costs far more or less than its neighbours of the same age, so it may
not be the brand's standard bottle") have anything to act on? Counted over every match gold line:
eval/match_gold_v1_1.json (5 bars), match_gold_final_v1.json (2 bars), match_gold_i3_v1.json (8 bars),
with the prices of the label files (same photo ids, same item order; checked).

Matcher: the rules (S1+S2+S2b+S3) and then the rest of menu import (embedding step, linking guards,
stored status), as `i3_match_eval.py --server-steps` without --llm. Catalog per bar as the harness
builds it: `service` for the v1.1 and final bars, `ops` (service + I3 additions) for the I3 bars.

Definitions
  line            one menu line of a photo (glass and bottle rows of a name are one line)
  brand+age only  i5_p59_age_only.age_only_readings: the brand rules find a brand and nothing but an age
                  is left
  (a)             a brand+age only line stored as confirmed (exact_match) to a product that has a sibling:
                  another product of the same brand that takes the same age (ProductInfo.fits_age)
  age band        the other lines of the same photo with a written age within +-BAND years, compared in
                  the same unit and pour (glass with glass); a band needs MIN_PEERS other lines
  outlier         price > HIGH x or < LOW x the median of the band (the line itself left out)
  (c)             for an outlier: is the gold another product than the one confirmed (the guard would be right)
"""

from __future__ import annotations

import argparse
import importlib
import json
import statistics
import sys
from collections import Counter
from pathlib import Path

import i3_match_eval as h
import i5_p59_age_only as age_only

BAND, MIN_PEERS = 3, 3
THRESHOLDS = ((2.0, 0.5), (1.5, 1 / 1.5))  # (HIGH, LOW): the first is the main definition
SOURCES = (  # (set name, gold file, label files, catalog variant)
    ("v1_1 (복춘·서로상·미라보·Beck·포레스트)", "eval/match_gold_v1_1.json",
     ("eval/labels_v1_1.json", "eval/labels_heldout_v1_1.json"), "service"),
    ("final (수이·오드비)", "eval/match_gold_final_v1.json", ("eval/labels_final_v1.json",), "service"),
    ("I3 (8곳)", "eval/match_gold_i3_v1.json", ("eval/labels_i3_v1.json",), "ops"),
)


def load(rel: str) -> dict:
    return json.loads((h.REPO_ROOT / rel).read_text(encoding="utf-8"))


def photo_lines(gold_items: list[dict], label_items: list[dict]) -> list[dict]:
    """Lines of a photo in order: name, gold of the first row, and the prices by (unit, pour_ml)."""
    lines: dict[str, dict] = {}
    for g, lab in zip(gold_items, label_items, strict=True):
        line = lines.setdefault(g["raw_name"], {"name": g["raw_name"], "gold": g["gold"], "prices": {}})
        if lab["price_krw"] is not None:
            line["prices"].setdefault((lab["unit"], lab["pour_ml"]), lab["price_krw"])
    return list(lines.values())


def written_age(name: str, staged) -> int | None:
    match = staged._AGE_WITH_UNIT.search(name)
    return int(match[1]) if match else None


def band_ratio(line: dict, others: list[dict]) -> dict | None:
    """The line's price against the median of its age band, in the first unit both sides have."""
    for column in sorted(line["prices"], key=lambda c: (c[0] != "glass", str(c[1]))):
        peers = [o["prices"][column] for o in others
                 if o["age"] is not None and abs(o["age"] - line["age"]) <= BAND and column in o["prices"]]
        if len(peers) >= MIN_PEERS:
            median = statistics.median(peers)
            return {"unit": column[0], "pour_ml": column[1], "price": line["prices"][column], "median": median,
                    "peers": len(peers), "ratio": line["prices"][column] / median}
    return None


def is_outlier(ratio: float, threshold: tuple[float, float]) -> bool:
    return ratio > threshold[0] or ratio < threshold[1]


def collect() -> tuple[list[dict], dict]:
    be = h.Backend(h.REPO_ROOT)
    staged = sys.modules["app.matching.staged"]
    guards = importlib.import_module("app.matching.linking_guards")
    seed = load("ai/catalog/catalog_v2_service.json")
    ops_seed = h.with_additions(seed, load(h.ADDITIONS_FILE))
    rows, totals = [], {}
    for set_name, gold_file, label_files, variant in SOURCES:
        gold = load(gold_file)
        labels = {p["photo_id"]: p["items"] for f in label_files for p in load(f)["photos"]}
        h.check_gold_names(gold, labels, " + ".join(label_files))
        photos, lines_of = [], {}
        for p in gold["photos"]:
            lines_of[p["photo_id"]] = photo_lines(p["items"], labels[p["photo_id"]])
            photos.append(h.Photo(p["bar"], p["photo_id"], [(x["name"], x["gold"]) for x in lines_of[p["photo_id"]]]))
        bars = list(dict.fromkeys(p.bar for p in photos))
        catalogs = {bar: h.build_catalog(be, bar, variant, ops_seed if variant == "ops" else seed) for bar in bars}
        base = {(p.photo_id, name): be.resolve(name, catalogs[p.bar].catalog) for p in photos for name, _ in p.lines}
        stored, _ = h.server_steps(photos, catalogs, base)
        totals[set_name] = {"gold_items": sum(len(p["items"]) for p in gold["photos"]), "photos": len(photos),
                            "catalog": f"{variant} ({seed.get('version')})"}
        for photo in photos:
            bc = catalogs[photo.bar]
            lines = lines_of[photo.photo_id]
            for line in lines:
                readings = age_only.age_only_readings(line["name"], bc.catalog, staged, guards)
                line["brand_age_only"] = bool(readings)
                line["age"] = written_age(line["name"], staged)
                if line["age"] is None and readings:
                    line["age"] = readings[0][1]
            for line in lines:
                r = stored[(photo.photo_id, line["name"])]
                g = h.gold_for(be, line["gold"], bc.key_to_id, True)
                gold_ids = {bc.key_to_id[x] for x in h.refs_of(be, g) if x in bc.key_to_id}
                row = {"set": set_name, "bar": photo.bar, "photo_id": photo.photo_id, "name": line["name"], "gold": g,
                       "gold_display": " | ".join(bc.display[i] for i in gold_ids) or g, "age": line["age"],
                       "brand_age_only": line["brand_age_only"], "status": r.status, "confirmed": None,
                       "siblings": [], "same_as_gold": None, "confirmed_edition": None,
                       "band": band_ratio(line, [o for o in lines if o is not line]) if line["age"] is not None else None,
                       "prices": {f"{u}/{ml}": v for (u, ml), v in line["prices"].items()}}
                if r.status == "exact_match":
                    product = bc.catalog.get_product(r.proposed_product_id)
                    row["confirmed"] = product.display_name
                    row["confirmed_edition"] = product.edition_name
                    row["same_as_gold"] = r.proposed_product_id in gold_ids
                    age = line["age"] if line["age"] is not None else product.age_years
                    if age is not None:
                        row["siblings"] = sorted(
                            s.display_name for pid in bc.catalog.get_brand_product_ids(product.brand_id)
                            if pid != product.product_id and age_only.fits_age(s := bc.catalog.get_product(pid), age))
                rows.append(row)
    return rows, totals


def md_cell(text) -> str:
    return str(text).replace("|", "\\|")


def won(value) -> str:
    return f"{value:,.0f}"


def to_md(rows: list[dict], totals: dict) -> str:
    sets = list(totals)
    high, low = THRESHOLDS[0]

    def table(header: list[str], body: list[list]) -> list[str]:
        return ["| " + " | ".join(header) + " |", "|" + "---|" * len(header),
                *("| " + " | ".join(md_cell(c) for c in r) + " |" for r in body), ""]

    def per_set(pick) -> list[int]:
        counts = [sum(1 for r in rows if r["set"] == s and pick(r)) for s in sets]
        return [*counts, sum(counts)]

    a_set = lambda r: r["brand_age_only"] and r["status"] == "exact_match" and bool(r["siblings"])  # noqa: E731
    out = ["# 가격 가드 사전 집계 (실험 A, 2026-12-02, API 호출 0회)", "",
           "스크립트 `ai/eval/i5_price_guard_count.py`. 매칭 코드는 바꾸지 않았다. 매처는 규칙(S1+S2+S2b+S3) + 서버 단계"
           "(임베딩 후보, 연결 가드, 저장 상태)이고 LLM 층은 없다. 카탈로그는 하네스가 매장별로 만드는 것"
           "(v1.1·final 매장은 `service`, I3 매장은 `ops`).", "",
           "## 정의", "",
           "- **줄**: 한 사진의 메뉴 줄 하나(같은 이름의 잔·병 행은 한 줄). **정답 행**은 잔·병을 따로 센 것.",
           "- **브랜드+연수만 적힌 줄**: 브랜드 규칙이 브랜드를 찾고 연수 말고는 남는 말이 없는 줄"
           "(`i5_p59_age_only.age_only_readings`, P59 1c와 같은 정의).",
           "- **(a) 가격 가드가 볼 줄**: 브랜드+연수만 적힌 줄이 확정(exact_match)됐고, 확정된 상품에 **형제 상품**"
           "(같은 브랜드, 같은 연수를 받는 다른 상품)이 카탈로그에 있는 줄.",
           f"- **같은 연수대**: 같은 사진에서 적힌 연수가 ±{BAND}년 안인 다른 줄. 같은 단위·용량(잔은 잔끼리)의 가격만 "
           f"비교하고, 비교할 다른 줄이 {MIN_PEERS}개 이상일 때만 판단한다(그보다 적으면 \"비교 불가\").",
           f"- **크게 벗어남**: 그 줄 가격이 연수대 중앙값(자기 줄 제외)의 {high:g}배 초과 또는 {low:g}배 미만. "
           f"민감도로 {THRESHOLDS[1][0]:g}배 / {THRESHOLDS[1][1]:.2f}배도 같이 적는다.",
           "- **(c) 가드가 맞았을까**: 벗어난 줄의 정답이 확정된 상품과 다른 상품이면 맞음, 같으면 틀림(맞는 확정을 막음).", "",
           "## 1. 정답 줄 수", ""]
    out += table(["", *sets, "합"], [
        ["정답 행 (잔·병 따로)", *[totals[s]["gold_items"] for s in sets], sum(t["gold_items"] for t in totals.values())],
        ["사진", *[totals[s]["photos"] for s in sets], sum(t["photos"] for t in totals.values())],
        ["줄", *per_set(lambda r: True)],
        ["연수가 적힌 줄", *per_set(lambda r: r["age"] is not None)],
        ["확정(exact_match)된 줄", *per_set(lambda r: r["status"] == "exact_match")],
        ["그중 정답과 다른 상품으로 확정 (FM)", *per_set(lambda r: r["status"] == "exact_match" and not r["same_as_gold"])],
        ["카탈로그", *[totals[s]["catalog"] for s in sets], ""],
    ])
    out += ["## 2. (a) 브랜드+연수만 적힌 줄", ""]
    out += table(["", *sets, "합"], [
        ["브랜드+연수만 적힌 줄", *per_set(lambda r: r["brand_age_only"])],
        ["그중 확정", *per_set(lambda r: r["brand_age_only"] and r["status"] == "exact_match")],
        ["**(a) 그중 확정된 상품에 형제 상품이 있음**", *per_set(a_set)],
        ["(a) 중 정답 = 확정 상품", *per_set(lambda r: a_set(r) and r["same_as_gold"])],
        ["(a) 중 정답 ≠ 확정 상품 (가드가 잡아야 할 줄)", *per_set(lambda r: a_set(r) and not r["same_as_gold"])],
        ["(a) 중 확정 상품에 에디션 이름이 있음", *per_set(lambda r: a_set(r) and bool(r["confirmed_edition"]))],
    ])
    for n, th in enumerate(THRESHOLDS):
        outlier = lambda r, th=th: r["band"] is not None and is_outlier(r["band"]["ratio"], th)  # noqa: E731
        title = "## 3. (b) 같은 사진 같은 연수대에서 가격이 크게 벗어난 줄" if n == 0 else "### 민감도"
        out += [f"{title} ({th[0]:g}배 초과 / {th[1]:.2f}배 미만)", ""]
        out += table(["", *sets, "합"], [
            ["연수가 적힌 줄 중 비교 가능", *per_set(lambda r: r["band"] is not None)],
            ["그중 벗어난 줄", *per_set(outlier)],
            ["벗어난 줄 중 확정된 줄", *per_set(lambda r: outlier(r) and r["status"] == "exact_match")],
            ["└ 정답 ≠ 확정 상품 (가드 맞음)", *per_set(lambda r: outlier(r) and r["status"] == "exact_match" and not r["same_as_gold"])],
            ["└ 정답 = 확정 상품 (가드 틀림)", *per_set(lambda r: outlier(r) and r["status"] == "exact_match" and r["same_as_gold"])],
            ["(a) 줄 중 비교 가능", *per_set(lambda r: a_set(r) and r["band"] is not None)],
            ["**(a) 줄 중 벗어난 줄**", *per_set(lambda r: a_set(r) and outlier(r))],
            ["└ 정답 ≠ 확정 상품 (가드 맞음)", *per_set(lambda r: a_set(r) and outlier(r) and not r["same_as_gold"])],
            ["└ 정답 = 확정 상품 (가드 틀림)", *per_set(lambda r: a_set(r) and outlier(r) and r["same_as_gold"])],
        ])

    def line_table(picked: list[dict]) -> list[str]:
        body = []
        for r in picked:
            b = r["band"]
            band = (f"{won(b['price'])} / {won(b['median'])} = {b['ratio']:.2f}배 ({b['unit']}, {b['peers']}줄)"
                    if b else "비교 불가 (" + ", ".join(f"{k} {won(v)}" for k, v in r["prices"].items()) + ")")
            verdict = "-" if r["status"] != "exact_match" else "맞음(다른 상품)" if not r["same_as_gold"] else "틀림(같은 상품)"
            body.append([r["photo_id"], r["name"], r["confirmed"] or f"({r['status']})", r["gold_display"],
                         len(r["siblings"]), band, verdict])
        return table(["사진", "줄", "확정 상품", "정답", "형제 수", "가격 / 연수대 중앙값", "가드가 막았다면"], body)

    main = THRESHOLDS[0]
    out += ["## 4. (c) 벗어난 줄 목록 (주 기준, 연수가 적힌 모든 줄)", ""]
    out += line_table([r for r in rows if r["band"] is not None and is_outlier(r["band"]["ratio"], main)])
    out += ["## 5. (a) 줄 가운데 정답이 확정 상품과 다른 줄 (가드가 잡아야 할 줄) 과 그 가격", ""]
    out += line_table([r for r in rows if a_set(r) and not r["same_as_gold"]])
    wide = THRESHOLDS[1]
    out += [f"## 6. (a) 줄 가운데 민감도 기준({wide[0]:g}배 / {wide[1]:.2f}배)에서 벗어난 줄", ""]
    out += line_table([r for r in rows if a_set(r) and r["band"] is not None and is_outlier(r["band"]["ratio"], wide)])
    brands = Counter(r["confirmed"] for r in rows if a_set(r))
    out += ["## 7. (a) 줄이 확정된 상품 (많은 순)", ""]
    out += table(["확정 상품", "줄 수", "형제 상품"], [
        [name, n, ", ".join(next(r["siblings"] for r in rows if a_set(r) and r["confirmed"] == name))[:160]]
        for name, n in brands.most_common()])
    return "\n".join(out)


def main(argv=None) -> None:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--md", type=Path, required=True)
    ap.add_argument("--json", type=Path)
    args = ap.parse_args(argv)
    rows, totals = collect()
    text = to_md(rows, totals)
    args.md.parent.mkdir(parents=True, exist_ok=True)
    args.md.write_text(text, encoding="utf-8", newline="\n")
    if args.json:
        args.json.write_text(json.dumps({"totals": totals, "rows": rows}, ensure_ascii=False, indent=1) + "\n",
                             encoding="utf-8", newline="\n")
    print(text)


if __name__ == "__main__":
    main()
