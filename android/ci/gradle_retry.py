#!/usr/bin/env python3
"""Stream Gradle output; retry only rate-limited dependency resolution in CI."""

from pathlib import Path
import re
import subprocess
import sys
import time


ROOT = Path(__file__).resolve().parents[2]
BACKOFF_SECONDS = (20, 60)


def rate_limited_dependency(output: str) -> bool:
    # A compiler/test failure must never get a second chance just because an
    # earlier dependency message or a test's own output mentioned HTTP 429.
    if re.search(r"There were failing tests|Compilation (?:error|failed)|^e: |"
                 r"[1-9]\d* (?:tests? failed|failures?|errors?)\b", output, re.MULTILINE):
        return False
    return bool(
        re.search(r"Received status code 429\b|HTTP(?:/\S+)? 429\b", output)
        and re.search(r"Could not (?:resolve|download|get resource|GET|HEAD)\b", output)
    )


def run_once(command: list[str]) -> tuple[int, str]:
    process = subprocess.Popen(command, cwd=ROOT, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, text=True,
                               encoding="utf-8", errors="replace")
    lines = []
    assert process.stdout is not None
    for line in process.stdout:
        print(line, end="", flush=True)
        lines.append(line)
    return process.wait(), "".join(lines)


def run_gradle(args: list[str], execute=run_once, sleep=time.sleep) -> int:
    wrapper = ROOT / ("gradlew.bat" if sys.platform == "win32" else "gradlew")
    command = [str(wrapper), *args]
    for attempt in range(len(BACKOFF_SECONDS) + 1):
        code, output = execute(command)
        if code == 0 or not rate_limited_dependency(output) or attempt == len(BACKOFF_SECONDS):
            return code
        delay = BACKOFF_SECONDS[attempt]
        print(f"Dependency repository returned HTTP 429; retrying Gradle in {delay}s "
              f"(attempt {attempt + 2}/{len(BACKOFF_SECONDS) + 1}).", flush=True)
        sleep(delay)
    raise AssertionError("unreachable")


if __name__ == "__main__":
    if not sys.argv[1:]:
        raise SystemExit("Usage: python3 android/ci/gradle_retry.py <Gradle tasks/options>")
    raise SystemExit(run_gradle(sys.argv[1:]))
