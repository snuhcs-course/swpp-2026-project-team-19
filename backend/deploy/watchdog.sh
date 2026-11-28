#!/usr/bin/env bash
# Restart the API when /health/ready keeps failing. Run every minute, as root, by
# bottlemap-api-watchdog.timer; see DEPLOY.md ("Watchdog").
#
# systemd already restarts the process when it exits (Restart=always). This covers what that
# cannot see: a process that is running but does not answer, or cannot reach the database,
# and a unit that gave up after too many failed starts.
set -euo pipefail

SERVICE="${WATCHDOG_SERVICE:-bottlemap-api}"
URL="${WATCHDOG_URL:-http://127.0.0.1:8000/health/ready}"
# systemd sets STATE_DIRECTORY from StateDirectory= in the unit.
STATE_DIR="${STATE_DIRECTORY:-/var/lib/bottlemap-api-watchdog}"
# The readiness check bounds a hanging query (statement_timeout 3s) but not a connection that
# cannot be opened, so the request must have its own limit.
TIMEOUT_SECONDS="${WATCHDOG_TIMEOUT_SECONDS:-5}"
FAILURES_BEFORE_RESTART="${WATCHDOG_FAILURES_BEFORE_RESTART:-3}"
# A database outage is not fixed by restarting, and each restart interrupts menu imports
# (an import resumed 3 times fails), so restart at most once in this many seconds.
RESTART_COOLDOWN_SECONDS="${WATCHDOG_RESTART_COOLDOWN_SECONDS:-600}"

failures_file="$STATE_DIR/failures"
last_restart_file="$STATE_DIR/last-restart"
mkdir -p "$STATE_DIR"

# deploy.sh holds this lock while it deploys or rolls back, and restarts and checks the API
# itself; the watchdog holds it for its own run so that a deployment waits for its restart.
# The file belongs to the user that deploys: open it read-only (enough for flock) and never
# create it, so that it stays writable for deploy.sh.
LOCK_FILE="${DEPLOY_LOCK_FILE:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/.deploy.lock}"
if [[ -e "$LOCK_FILE" ]]; then
	exec 9<"$LOCK_FILE"
	if ! flock -n 9; then
		echo "deployment in progress; skipping the check"
		echo 0 >"$failures_file"
		exit 0
	fi
fi

read_number() {
	local value
	value="$(cat "$1" 2>/dev/null || true)"
	[[ "$value" =~ ^[0-9]+$ ]] && echo "$value" || echo 0
}

state="$(systemctl is-active "$SERVICE" || true)"
if [[ "$state" == "inactive" ]]; then
	# Stopped on purpose (systemctl stop); a crash shows as activating or failed instead.
	echo 0 >"$failures_file"
	exit 0
fi

if curl -fsS --max-time "$TIMEOUT_SECONDS" -o /dev/null "$URL" 2>/dev/null; then
	echo 0 >"$failures_file"
	exit 0
fi

failures=$(($(read_number "$failures_file") + 1))
echo "$failures" >"$failures_file"
echo "readiness check failed ($failures/$FAILURES_BEFORE_RESTART), service $state"
if ((failures < FAILURES_BEFORE_RESTART)); then
	exit 0
fi

now="$(date +%s)"
since_restart=$((now - $(read_number "$last_restart_file")))
if ((since_restart < RESTART_COOLDOWN_SECONDS)); then
	echo "not restarting: last restart was ${since_restart}s ago (cooldown ${RESTART_COOLDOWN_SECONDS}s)"
	exit 0
fi

echo "restarting $SERVICE after $failures failed checks"
# A unit that hit its start limit refuses a restart until reset.
systemctl reset-failed "$SERVICE" || true
echo "$now" >"$last_restart_file"
echo 0 >"$failures_file"
systemctl restart "$SERVICE"
