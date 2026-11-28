#!/usr/bin/env bash
# Redeploy on the server: update the code, install dependencies, migrate, restart, check.
# If a step after the pull fails or the API is not ready, put back the commit that was running.
#
#   ~/swpp-2026-project-team-19/backend/deploy/deploy.sh            # current branch
#   ~/swpp-2026-project-team-19/backend/deploy/deploy.sh main       # switch to a branch first
set -euo pipefail

# A command run over SSH (automatic deployment) skips the login profile that puts uv on PATH.
export PATH="$HOME/.local/bin:$PATH"

BACKEND_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$BACKEND_DIR"

READY_URL="http://127.0.0.1:8000/health/ready"
READY_WAIT_SECONDS="${DEPLOY_READY_WAIT_SECONDS:-60}"
LOCK_WAIT_SECONDS="${DEPLOY_LOCK_WAIT_SECONDS:-600}"
# Shared with watchdog.sh, which skips its check while a deployment holds it.
LOCK_FILE="${DEPLOY_LOCK_FILE:-$BACKEND_DIR/.deploy.lock}"

exec 9>>"$LOCK_FILE"
if ! flock -w "$LOCK_WAIT_SECONDS" 9; then
	echo "another deployment has held $LOCK_FILE for ${LOCK_WAIT_SECONDS}s; not deploying" >&2
	exit 1
fi

wait_until_ready() {
	local deadline=$((SECONDS + READY_WAIT_SECONDS))
	while ((SECONDS < deadline)); do
		# /health/ready bounds a hanging query, not a connection that cannot be opened.
		if curl -fsS --max-time 5 -o /dev/null "$READY_URL" 2>/dev/null; then
			return 0
		fi
		sleep 1
	done
	return 1
}

show_logs() {
	echo "recent logs:" >&2
	sudo journalctl -u bottlemap-api -n 50 --no-pager >&2
}

# A process that dies at start-up is restarted every 3 seconds and soon hits the unit's start
# limit (10 in 5 minutes), after which systemd refuses any start, ours included, until reset.
restart_service() {
	sudo systemctl reset-failed bottlemap-api 2>/dev/null || true
	sudo systemctl restart bottlemap-api
}

current_revision() {
	uv run --no-sync --env-file .env alembic current 2>/dev/null | awk 'NR == 1 { print $1 }' || true
}

branch="${1:-$(git rev-parse --abbrev-ref HEAD)}"
previous="$(git rev-parse HEAD)"
# The branch checked out before, or empty when HEAD is detached; the rollback returns to it.
previous_branch="$(git symbolic-ref -q --short HEAD || true)"
previous_revision="$(current_revision)"
echo "==> code: $branch (running $(git log --oneline -1))"
git fetch origin
git checkout "$branch"
git pull --ff-only origin "$branch"

failed=""
migrated=""
echo "==> dependencies"
if ! uv sync --frozen --no-dev; then
	failed="dependencies"
else
	echo "==> migrations"
	if ! uv run --no-sync --env-file .env alembic upgrade head; then
		# PostgreSQL runs the upgrade in one transaction, so a failed one leaves the schema as it was.
		failed="migrations"
	else
		new_revision="$(current_revision)"
		[[ "$new_revision" != "$previous_revision" ]] && migrated="yes"
		echo "==> restart"
		if ! restart_service; then
			failed="restart (systemctl refused it)"
		elif wait_until_ready; then
			echo "==> ready: $(git log --oneline -1)"
			exit 0
		else
			failed="readiness (no answer from /health/ready within ${READY_WAIT_SECONDS}s)"
		fi
	fi
fi

echo "deployment failed: $failed" >&2
show_logs
if [[ "$(git rev-parse HEAD)" == "$previous" ]]; then
	echo "no new commit to roll back from" >&2
	exit 1
fi

echo "==> rolling back to $(git log --oneline -1 "$previous")" >&2
if [[ "$previous_branch" == "$branch" ]]; then
	# Moves the branch back to an ancestor of origin's, so the next deployment fast-forwards again.
	# --keep leaves local changes alone.
	git reset --keep "$previous"
elif [[ -n "$previous_branch" ]]; then
	# Another branch was running: go back to it and leave the deployed branch where origin has it,
	# never moving it to that other branch's commit.
	git checkout "$previous_branch"
else
	git checkout --detach "$previous"
fi
uv sync --frozen --no-dev
if ! restart_service; then
	echo "systemctl refused to start the previous commit; see the logs above" >&2
elif wait_until_ready; then
	echo "==> rolled back and ready: $(git log --oneline -1)" >&2
else
	echo "the previous commit is not ready either: the cause may be outside the code (the database?)" >&2
	show_logs
fi
if [[ -n "$migrated" ]]; then
	echo "migrations are not rolled back: the database stays at ${new_revision:-unknown}," \
		"${previous_revision:-unknown} before (DEPLOY.md, \"Rollback\")" >&2
fi
exit 1
