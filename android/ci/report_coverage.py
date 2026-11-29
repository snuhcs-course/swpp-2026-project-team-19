#!/usr/bin/env python3
"""Validate and summarize AGP's JaCoCo HTML report for JVM local unit tests.

AI-assisted with ChatGPT (2026-11-05). Human review required before merge.
"""

import argparse
import html
import json
import os
from pathlib import Path
import re
import xml.etree.ElementTree as ET


ROW_RE = re.compile(r"<tr\b[^>]*>(.*?)</tr>", re.DOTALL)
CELL_RE = re.compile(r"<td\b[^>]*>(.*?)</td>", re.DOTALL)
TAG_RE = re.compile(r"<[^>]*>")


def table_rows(document: str, section: str) -> list[list[str]]:
    match = re.search(rf"<{section}>(.*?)</{section}>", document, re.DOTALL)
    if not match:
        raise ValueError(f"Missing JaCoCo {section} table section")
    return [
        [html.unescape(TAG_RE.sub("", cell)).strip() for cell in CELL_RE.findall(row)]
        for row in ROW_RE.findall(match.group(1))
    ]


def count(value: str) -> int:
    return int(value.replace(",", ""))


def coverage_totals(cells: list[str]) -> dict[str, int]:
    if len(cells) != 13:
        raise ValueError(f"Expected 13 JaCoCo total columns, got {len(cells)}")
    missed_instructions, total_instructions = map(count, re.findall(r"[\d,]+", cells[1]))
    missed_branches, total_branches = map(count, re.findall(r"[\d,]+", cells[3]))
    missed_lines, total_lines = count(cells[7]), count(cells[8])
    for missed, total in (
        (missed_instructions, total_instructions),
        (missed_branches, total_branches),
        (missed_lines, total_lines),
    ):
        if not 0 <= missed <= total:
            raise ValueError(f"Invalid JaCoCo counter: missed={missed}, total={total}")
    return {
        "covered_instructions": total_instructions - missed_instructions,
        "total_instructions": total_instructions,
        "covered_branches": total_branches - missed_branches,
        "total_branches": total_branches,
        "covered_lines": total_lines - missed_lines,
        "total_lines": total_lines,
    }


def percent(covered: int, total: int) -> str:
    return f"{100 * covered / total:.2f}%" if total else "N/A"


def passes_line_gate(covered: int, total: int, minimum: float) -> bool:
    return total > 0 and covered * 100 >= minimum * total


def class_group(class_name: str) -> str | None:
    # Exploratory classification only, NOT a team-approved coverage denominator.
    if "ViewModel" in class_name:
        return "ViewModel-related"
    if "Mapper" in class_name or "Dto" in class_name or "DTO" in class_name:
        return "Mapper/DTO-related"
    if "Repository" in class_name or "Source" in class_name:
        return "Repository/Source-related"
    return None


def summarize_sources(report_dir: Path, policy: dict) -> dict:
    """Use JaCoCo source counters, never class-name guesses or averaged rates."""
    root = ET.parse(report_dir / "report.xml").getroot()
    excluded = set(policy["excluded_source_files"])
    if len(excluded) != len(policy["excluded_source_files"]):
        raise ValueError("Duplicate source exclusions")
    buckets = {key: {f"{status}_{metric}": 0
                        for status in ("covered", "total")
                        for metric in ("lines", "branches", "instructions")}
               for key in ("included", "excluded")}
    files = []
    seen = set()
    for package in root.findall("package"):
        for source in package.findall("sourcefile"):
            name = f"{package.attrib['name']}/{source.attrib['name']}"
            if name in seen:
                raise ValueError(f"Duplicate source file: {name}")
            seen.add(name)
            counts = {}
            for metric, kind in (("lines", "LINE"), ("branches", "BRANCH"),
                                 ("instructions", "INSTRUCTION")):
                counter = source.find(f"counter[@type='{kind}']")
                covered = int(counter.attrib["covered"]) if counter is not None else 0
                missed = int(counter.attrib["missed"]) if counter is not None else 0
                if min(covered, missed) < 0:
                    raise ValueError(f"Invalid XML counter: {name}")
                counts[f"covered_{metric}"] = covered
                counts[f"total_{metric}"] = covered + missed
            bucket = "excluded" if name in excluded else "included"
            for key, value in counts.items():
                buckets[bucket][key] += value
            files.append({"source": name, "excluded": name in excluded, **counts})
    if not seen or buckets["included"]["total_lines"] == 0:
        raise ValueError("No included executable source lines")
    # A stale/mistyped policy must not silently change what is being measured.
    if excluded - seen:
        raise ValueError(f"Excluded sources missing from report: {sorted(excluded - seen)}")
    overall = summarize(report_dir)["overall"]
    for key, value in overall.items():
        if sum(bucket[key] for bucket in buckets.values()) != value:
            raise ValueError(f"XML source totals disagree with HTML total: {key}")
    return {**buckets, "files": files}


def summarize(report_dir: Path) -> dict:
    landing = report_dir / "index.html"
    if not landing.is_file() or not landing.stat().st_size:
        raise ValueError(f"Missing or empty JaCoCo HTML index: {landing}")
    totals = table_rows(landing.read_text(encoding="utf-8"), "tfoot")
    if len(totals) != 1 or totals[0][0] != "Total":
        raise ValueError("JaCoCo report lacks the Total row")
    overall = coverage_totals(totals[0])
    if overall["total_lines"] == 0 or overall["covered_lines"] == 0:
        raise ValueError("JaCoCo measured zero executable or covered app lines")

    groups = {
        group: {"covered_lines": 0, "total_lines": 0, "classes": 0}
        for group in ("ViewModel-related", "Mapper/DTO-related", "Repository/Source-related")
    }
    for package_index in report_dir.glob("com.zerotoone.bottlemap*/index.html"):
        for cells in table_rows(package_index.read_text(encoding="utf-8"), "tbody"):
            if not cells:
                continue
            group = class_group(cells[0])
            if group is None:
                continue
            # JaCoCo omits empty instruction/branch bar cells on some class rows.
            # The final six metric columns (Missed Lines, Lines, ...) are stable.
            missed, total = count(cells[-6]), count(cells[-5])
            if not 0 <= missed <= total:
                raise ValueError(f"Invalid JaCoCo class line counter in {package_index}")
            groups[group]["covered_lines"] += total - missed
            groups[group]["total_lines"] += total
            groups[group]["classes"] += 1

    # Class-name buckets are exploratory, not a CI quality gate. A rename or
    # refactor may leave a bucket empty even when overall coverage is valid.
    # The summary displays N/A for zero denominators via percent().
    return {"overall": overall, "groups": groups}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report_dir", type=Path)
    parser.add_argument("--kind", choices=("jvm", "instrumentation"), default="jvm",
                        help="Identify which Android test suite produced the coverage")
    parser.add_argument("--policy", type=Path,
                        default=Path(__file__).with_name("coverage_policy.json"))
    args = parser.parse_args()
    results = summarize(args.report_dir)
    results["coverage_kind"] = args.kind
    overall = results["overall"]

    if args.kind == "jvm":
        policy = json.loads(args.policy.read_text(encoding="utf-8"))
        minimum = policy["minimum_line_percent"]
        if not isinstance(minimum, (int, float)) or not 0 < minimum <= 100:
            raise ValueError("minimum_line_percent must be in (0, 100]")
        results["sources"] = summarize_sources(args.report_dir, policy)
        included = results["sources"]["included"]
        passed = passes_line_gate(included["covered_lines"], included["total_lines"], minimum)
        results["gate"] = {"minimum_line_percent": minimum, "passed": passed}

    report = [
        ("## Android JVM unit-test coverage (JaCoCo)"
         if args.kind == "jvm"
         else "## Android instrumentation / Compose coverage (JaCoCo, API 35 emulator)"),
        "",
        "| Metric | Covered | Total | Coverage |",
        "|---|---:|---:|---:|",
    ]
    for metric in ("lines", "branches", "instructions"):
        covered, total = overall[f"covered_{metric}"], overall[f"total_{metric}"]
        report.append(f"| {metric.title()} | {covered:,} | {total:,} | {percent(covered, total)} |")
    if args.kind == "jvm":
        report += ["", "I5-P29 JVM criterion (explicit Compose presentation files excluded):",
                   "", "| Scope | Covered lines | Total lines | Coverage |",
                   "|---|---:|---:|---:|"]
        for label, values in (("Included JVM source", included),
                              ("Excluded Compose presentation", results["sources"]["excluded"]),
                              ("I4-style whole app (comparison)", overall)):
            report.append(f"| {label} | {values['covered_lines']:,} | "
                          f"{values['total_lines']:,} | "
                          f"{percent(values['covered_lines'], values['total_lines'])} |")
        report += ["", f"Line coverage gate: {'PASS' if passed else 'FAIL'} (>= {minimum}%, "
                   "compared before rounding). Branch/instruction coverage is diagnostic."]
    report += [
        "",
        "Exploratory class-name grouping (not an approved threshold):",
        "",
        "| Layer | Covered lines | Total lines | Line coverage |",
        "|---|---:|---:|---:|",
    ]
    for layer, metrics in results["groups"].items():
        report.append(
            f"| {layer} | {metrics['covered_lines']:,} | {metrics['total_lines']:,} | "
            f"{percent(metrics['covered_lines'], metrics['total_lines'])} |"
        )
    if args.kind == "jvm":
        provenance = (
            "Some JVM tests render Compose with Robolectric; they do not validate on-device SDK behavior. "
            "The unfiltered I4-style figure above retains compiled Compose/UI classes. "
            "Only the explicit source-file list in coverage_policy.json is excluded from the I5 gate."
        )
    else:
        provenance = (
            "Instrumentation tests execute on the API 35 emulator, including Compose UI; "
            "they use local fakes and do not validate production service integrations or pixel parity."
        )
    report += [
        "",
        provenance,
        "JVM and instrumentation coverage are reported separately, not combined or averaged. "
        + ("The JVM line-coverage criterion is enforced; instrumentation has no numerical gate."
           if args.kind == "jvm" else "This instrumentation check requires valid nonzero coverage only."),
        "",
    ]
    summary = "\n".join(report)
    print(summary)
    (args.report_dir / "coverage-summary.md").write_text(summary + "\n", encoding="utf-8")
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as stream:
            stream.write(summary + "\n")
    (args.report_dir / "coverage-summary.json").write_text(
        json.dumps(results, indent=2, ensure_ascii=False) + "\n", encoding="utf-8"
    )
    if args.kind == "jvm" and not passed:
        raise SystemExit("Android JVM source-line coverage is below the I5-P29 criterion")


if __name__ == "__main__":
    main()
