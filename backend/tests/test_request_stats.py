"""scripts/request_stats.py: the report on the request log lines (I5-P39)."""

import io
from datetime import datetime

import pytest

from scripts.request_stats import Request, busiest_window, format_report, main, parse_line, percentile, read


def iso(minute: str, method: str, path: str, status: int, ms: int) -> str:
    return f"2026-11-29T{minute}:07+09:00 ip-10-0-0-1 uvicorn[812]: request method={method} path={path} status={status} ms={ms}\n"


def test_a_line_in_each_journalctl_format():
    short = "Nov  9 13:05:59 ip-10-0-0-1 uvicorn[812]: request method=GET path=/api/bars/{barId} status=200 ms=42"
    iso_line = "2026-11-29T13:05:59+0900 ip-10-0-0-1 uvicorn[812]: request method=POST path=<unmatched> status=404 ms=3"

    # `-o short` has no year.
    assert parse_line(short) == Request("GET", "/api/bars/{barId}", 200, 42, datetime(2000, 11, 9, 13, 5))
    request = parse_line(iso_line)
    assert (request.method, request.path, request.status, request.ms) == ("POST", "<unmatched>", 404, 3)
    assert request.minute == datetime(2026, 11, 29, 13, 5)
    assert parse_line("request method=GET path=/health status=200 ms=1").minute is None


@pytest.mark.parametrize(
    "line",
    [
        'Nov 29 13:05:59 host uvicorn[812]: INFO:     127.0.0.1:5000 - "GET /health HTTP/1.1" 200',
        "Nov 29 13:05:59 host uvicorn[812]: Recovering 1 menu imports interrupted by a restart: x",
        "Nov 29 13:05:59 host uvicorn[812]: request method=GET path=/health status=200",
        "",
    ],
)
def test_other_lines_are_skipped(line):
    assert parse_line(line) is None


def test_percentiles_use_the_nearest_rank():
    ms = list(range(1, 101))

    assert [percentile(ms, p) for p in (50, 95, 99)] == [50, 95, 99]
    assert [percentile([7], p) for p in (50, 95, 99)] == [7, 7, 7]
    assert [percentile([1, 2, 3, 4], p) for p in (50, 95, 99)] == [2, 4, 4]
    assert percentile([5, 9], 0) == 5


def test_the_busiest_ten_minutes():
    per_minute = {
        datetime(2026, 11, 29, 12, 0): 5,
        datetime(2026, 11, 29, 12, 9): 5,
        datetime(2026, 11, 29, 12, 10): 6,
        datetime(2026, 11, 29, 12, 30): 10,
    }

    # 12:00-12:09 has 10, 12:09-12:18 has 11, 12:30-12:39 has 10.
    assert busiest_window(per_minute) == (datetime(2026, 11, 29, 12, 9), 11)
    assert busiest_window({}) is None
    # A tie keeps the earliest.
    assert busiest_window({datetime(2026, 1, 1, 0, 0): 2, datetime(2026, 1, 1, 1, 0): 2}) == (
        datetime(2026, 1, 1, 0, 0),
        2,
    )


SAMPLE = (
    [iso("12:00", "GET", "/api/search/bars", 200, ms) for ms in (10, 20, 30, 40)]
    + [iso("12:01", "GET", "/api/search/bars", 503, 900)]
    + [iso("12:15", "POST", "/api/bars/{barId}/menu-imports", 202, 120)]
    + [iso("12:15", "GET", "<unmatched>", 404, 1)]
    + [iso("12:16", "GET", "/api/bars/{barId}/menu", 500, 50)]
    + ['2026-11-29T12:16:00+09:00 host uvicorn[812]: INFO: "GET /health HTTP/1.1" 200\n']
)


def test_the_report():
    report = format_report(read(SAMPLE))
    lines = report.splitlines()

    assert lines[0].split() == ["method", "path", "count", "p50", "p95", "p99", "5xx"]
    # The most requested route first; the rest by method and path.
    assert lines[1].split() == ["GET", "/api/search/bars", "5", "30", "900", "900", "1"]
    assert lines[2].split() == ["GET", "/api/bars/{barId}/menu", "1", "50", "50", "50", "1"]
    assert lines[3].split() == ["GET", "<unmatched>", "1", "1", "1", "1", "0"]
    assert lines[4].split() == ["POST", "/api/bars/{barId}/menu-imports", "1", "120", "120", "120", "0"]
    assert lines[5].split() == ["all", "8", "30", "900", "900", "2"]
    assert "5xx: 2 of 8 (25.00%)" in lines
    assert "Busiest 10 minutes: 2026-11-29 12:00 to 2026-11-29 12:09, 5 requests" in lines
    minutes = lines[lines.index("Requests per minute:") + 1 :]
    assert [line.split() for line in minutes] == [
        ["2026-11-29", "12:00", "4"],
        ["2026-11-29", "12:01", "1"],
        ["2026-11-29", "12:15", "2"],
        ["2026-11-29", "12:16", "1"],
    ]


def test_the_short_format_prints_minutes_without_a_year():
    lines = ["Nov 29 12:00:01 host uvicorn[812]: request method=GET path=/health status=200 ms=1\n"] * 3

    report = format_report(read(lines))

    assert "Busiest 10 minutes: Nov 29 12:00 to Nov 29 12:09, 3 requests" in report
    assert "Nov 29 12:00       3" in report


def test_lines_without_a_time_stamp_still_count():
    report = format_report(read(["request method=GET path=/health status=200 ms=4\n"]))

    assert "5xx: 0 of 1 (0.00%)" in report
    assert "Requests per minute: no time stamps (use journalctl -o short-iso)." in report


def test_no_request_lines():
    assert format_report(read(["nothing here\n"])) == "No request lines found.\n"


def test_main_reads_stdin_and_files_and_writes_nothing_else(tmp_path):
    saved = tmp_path / "requests.log"
    saved.write_text("".join(SAMPLE[:4]), encoding="utf-8")
    before = saved.read_bytes()

    from_stdin, from_files = io.StringIO(), io.StringIO()
    assert main([], stdin=io.StringIO("".join(SAMPLE)), stdout=from_stdin) == 0
    assert main([str(saved), "-"], stdin=io.StringIO("".join(SAMPLE[4:])), stdout=from_files) == 0

    assert from_stdin.getvalue() == from_files.getvalue() == format_report(read(SAMPLE))
    assert saved.read_bytes() == before
    assert [p.name for p in tmp_path.iterdir()] == ["requests.log"]
