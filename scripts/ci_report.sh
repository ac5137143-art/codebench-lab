#!/usr/bin/env bash
# Posts the tail of a CI log to an issue so failures are diagnosable without Actions log access.
# Usage: scripts/ci_report.sh "<workflow/job label>" <log file> [lines]
set -euo pipefail
LABEL="${1:?label required}"
LOG="${2:-/tmp/ci.log}"
LINES="${3:-120}"
TITLE="CI: ${LABEL} log"
if [ -z "${GH_TOKEN:-}" ]; then
  echo "GH_TOKEN not set; skipping report"
  exit 0
fi
RUN_URL="${GITHUB_SERVER_URL:-https://github.com}/${GITHUB_REPOSITORY:-}/actions/runs/${GITHUB_RUN_ID:-}"
{
  echo "run: ${RUN_URL}"
  echo "commit: ${GITHUB_SHA:-unknown}"
  echo
  echo '```'
  if [ -f "$LOG" ]; then
    tail -n "$LINES" "$LOG"
  else
    echo "(log file $LOG not found)"
  fi
  echo '```'
} > /tmp/ci_report_body.md
NUM=$(gh issue list --state open --json number,title --jq ".[] | select(.title==\"$TITLE\") | .number" | sed -n '1p')
if [ -n "$NUM" ]; then
  gh issue comment "$NUM" --body-file /tmp/ci_report_body.md
else
  gh issue create --title "$TITLE" --body-file /tmp/ci_report_body.md
fi
