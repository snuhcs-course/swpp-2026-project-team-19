"""Summarize the API's request log lines (app/core/request_log.py) from journalctl output (I5-P39).

Reads only: it takes the lines from files or stdin and prints a report, nothing else.

    # on the server, the last day
    journalctl -u bottlemap-api -o short-iso --since "24 hours ago" | python3 scripts/request_stats.py
    # a saved copy
    python3 scripts/request_stats.py requests.log

The report has, for each method and route template, the number of requests, p50, p95 and p99 in
ms and the number of 5xx; the 5xx count and share of all requests; the requests in each minute;
and the 10 minutes with the most requests. Percentiles use the nearest rank: p95 is the smallest
duration that at least 95% of the requests did not exceed.

Minutes come from the journalctl time stamp at the start of each line, in `-o short-iso` or the
default `-o short` format. Lines without one (`-o cat`) still count in the other sections.
Other lines in the output (warnings, uvicorn's access log) are skipped.
"""

import argparse
import math
import re
import sys
from collections import Counter, defaultdict
from collections.abc import Iterable
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from typing import TextIO

REQUEST = re.compile(r"\brequest method=(?P<method>\S+) path=(?P<path>\S+) status=(?P<status>\d{3}) ms=(?P<ms>\d+)\s*$")
ISO_MINUTE = re.compile(r"^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2})")
SHORT_MINUTE = re.compile(r"^([A-Z][a-z]{2} [ \d]\d \d{2}:\d{2})")
WINDOW = timedelta(minutes=10)


@dataclass(frozen=True)
class Request:
    method: str
    path: str
    status: int
    ms: int
    minute: datetime | None


def minute_of(line: str) -> datetime | None:
    if match := ISO_MINUTE.match(line):
        return datetime.strptime(match.group(1), "%Y-%m-%dT%H:%M")
    if match := SHORT_MINUTE.match(line):
        # `-o short` has no year; the minutes are only compared with each other.
        return datetime.strptime("2000 " + " ".join(match.group(1).split()), "%Y %b %d %H:%M")
    return None


def parse_line(line: str) -> Request | None:
    match = REQUEST.search(line)
    if match is None:
        return None
    return Request(match["method"], match["path"], int(match["status"]), int(match["ms"]), minute_of(line))


def percentile(sorted_ms: list[int], p: float) -> int:
    """Nearest rank of a sorted, non-empty list."""
    rank = max(1, math.ceil(p / 100 * len(sorted_ms)))
    return sorted_ms[rank - 1]


def busiest_window(per_minute: dict[datetime, int]) -> tuple[datetime, int] | None:
    """The start of the 10 minutes with the most requests and that number; the earliest on a tie."""
    minutes = sorted(per_minute)
    best: tuple[datetime, int] | None = None
    end = total = 0
    for start in minutes:
        while end < len(minutes) and minutes[end] < start + WINDOW:
            total += per_minute[minutes[end]]
            end += 1
        if best is None or total > best[1]:
            best = (start, total)
        total -= per_minute[start]
    return best


@dataclass
class Report:
    durations: dict[tuple[str, str], list[int]] = field(default_factory=lambda: defaultdict(list))
    errors: Counter = field(default_factory=Counter)
    per_minute: Counter = field(default_factory=Counter)
    total: int = 0
    with_year: bool = True

    def add(self, request: Request) -> None:
        key = (request.method, request.path)
        self.durations[key].append(request.ms)
        if request.status >= 500:
            self.errors[key] += 1
        if request.minute is not None:
            self.per_minute[request.minute] += 1
            if request.minute.year == 2000:
                self.with_year = False
        self.total += 1

    @property
    def server_errors(self) -> int:
        return sum(self.errors.values())


def read(lines: Iterable[str]) -> Report:
    report = Report()
    for line in lines:
        if request := parse_line(line):
            report.add(request)
    return report


def format_report(report: Report) -> str:
    if report.total == 0:
        return "No request lines found.\n"
    fmt = "%Y-%m-%d %H:%M" if report.with_year else "%b %d %H:%M"
    out = [f"{'method':<7} {'path':<48} {'count':>7} {'p50':>7} {'p95':>7} {'p99':>7} {'5xx':>5}"]
    rows = sorted(report.durations.items(), key=lambda item: (-len(item[1]), item[0]))
    for (method, path), durations in rows:
        ms = sorted(durations)
        out.append(
            f"{method:<7} {path:<48} {len(ms):>7} {percentile(ms, 50):>7} {percentile(ms, 95):>7}"
            f" {percentile(ms, 99):>7} {report.errors[(method, path)]:>5}"
        )
    everything = sorted(ms for durations in report.durations.values() for ms in durations)
    out.append(
        f"{'all':<7} {'':<48} {report.total:>7} {percentile(everything, 50):>7} {percentile(everything, 95):>7}"
        f" {percentile(everything, 99):>7} {report.server_errors:>5}"
    )
    out.append("")
    out.append(f"5xx: {report.server_errors} of {report.total} ({report.server_errors / report.total:.2%})")
    out.append("")
    if not report.per_minute:
        out.append("Requests per minute: no time stamps (use journalctl -o short-iso).")
        return "\n".join(out) + "\n"
    start, count = busiest_window(report.per_minute)
    end = start + WINDOW - timedelta(minutes=1)
    out.append(f"Busiest 10 minutes: {start.strftime(fmt)} to {end.strftime(fmt)}, {count} requests")
    out.append("")
    out.append("Requests per minute:")
    for minute in sorted(report.per_minute):
        out.append(f"{minute.strftime(fmt)} {report.per_minute[minute]:>7}")
    return "\n".join(out) + "\n"


def main(argv: list[str] | None = None, stdin: TextIO = sys.stdin, stdout: TextIO = sys.stdout) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("files", nargs="*", help="journalctl output to read; stdin when none or '-'")
    args = parser.parse_args(argv)

    def lines() -> Iterable[str]:
        for name in args.files or ["-"]:
            if name == "-":
                yield from stdin
            else:
                with open(name, encoding="utf-8", errors="replace") as file:
                    yield from file

    stdout.write(format_report(read(lines())))
    return 0


if __name__ == "__main__":
    sys.exit(main())
