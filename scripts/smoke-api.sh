#!/usr/bin/env bash
# Smoke-check the read-only dashboard API against the seeded database.
# Prereq: `docker compose up -d` and the backend running on $BASE (default http://localhost:8080).
# Prints each request, its HTTP status and (truncated) body; exits non-zero on an unexpected status.
set -u
BASE="${BASE:-http://localhost:8080}"
fail=0

check() { # expected_status path
  local expected="$1" path="$2" body status
  body=$(curl -s -w $'\n%{http_code}' "$BASE$path")
  status="${body##*$'\n'}"; body="${body%$'\n'*}"
  if [ "$status" = "$expected" ]; then mark="OK  "; else mark="FAIL"; fail=1; fi
  printf '%s %s  GET %s\n     %s\n' "$mark" "$status" "$path" "$(printf '%s' "$body" | cut -c1-220)"
}

check 200 "/api/health"
check 200 "/api/lots"
check 200 "/api/dashboard/yield-trend"
check 200 "/api/dashboard/yield-trend?lotId=5"
check 200 "/api/dashboard/yield-trend?from=2026-11-04&to=2026-11-08"
check 400 "/api/dashboard/yield-trend?from=2026-11-10&to=2026-11-01"   # from > to: error, not []
check 200 "/api/dashboard/yield-trend?from=2027-01-01&to=2027-01-31"   # valid range, no data: []
check 400 "/api/dashboard/yield-trend?from=2026-13-01"
check 404 "/api/dashboard/yield-trend?lotId=999"
check 200 "/api/dashboard/bin-pareto"
check 200 "/api/dashboard/bin-pareto?lotId=5"
check 200 "/api/dashboard/wafer-map?waferId=13"
check 400 "/api/dashboard/wafer-map"
check 404 "/api/dashboard/wafer-map?waferId=999"

exit $fail
