#!/usr/bin/env bash
# End-to-end check of the CSV import (Vue-less): backend -> Python data-service -> PostgreSQL / MongoDB.
# Prereq: freshly seeded databases (docker compose down -v && docker compose up -d),
#         data-service on :8000 and backend on $BASE (default http://localhost:8080).
# Exits non-zero if any check fails.
set -u
BASE="${BASE:-http://localhost:8080}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SAMPLE="$ROOT/data/sample/test_results_sample.csv"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
fail=0

psql_q() { docker exec semiinsight-postgres psql -U "${POSTGRES_USER:-semi}" -d "${POSTGRES_DB:-semiinsight}" -tAc "$1"; }
mongo_q() { docker exec semiinsight-mongo mongosh -u "${MONGO_ROOT_USER:-semi}" -p "${MONGO_ROOT_PASSWORD:-semi_dev_password}" \
              --authenticationDatabase admin "${MONGO_DB:-semiinsight}" --quiet --eval "$1"; }
upload() { curl -s -o "$TMP/body.json" -w '%{http_code}' -F "file=@$1" "$BASE/api/imports"; }
field() { python3 -c "import json,sys; d=json.load(open('$TMP/body.json')); print(eval(sys.argv[1]))" "$1"; }
check() { # description expected actual
  if [ "$2" = "$3" ]; then echo "OK    $1: $3"; else echo "FAIL  $1: expected '$2', got '$3'"; fail=1; fi
}
dies() { psql_q "SELECT count(*) FROM test_results t JOIN wafers w ON w.id=t.wafer_id JOIN lots l ON l.id=w.lot_id WHERE l.lot_code='$1'"; }

echo "== 1. sample CSV (LOT-2611-09, 3 dirty rows)"
check "HTTP" 201 "$(upload "$SAMPLE")"
JOB=$(field "d['id']")
check "status" COMPLETED_WITH_REJECTIONS "$(field "d['status']")"
check "accepted / rejected / total" "156/3/159" "$(field "f\"{d['acceptedRows']}/{d['rejectedRows']}/{d['totalRows']}\"")"
check "rejection reasons" "158:DUPLICATE_DIE 159:MISSING_BIN 160:COORDINATE_OUT_OF_RANGE" \
      "$(field "' '.join(f\"{r['rowNumber']}:{r['reason']}\" for r in d['rejections'])")"
check "dies in PostgreSQL" 156 "$(dies LOT-2611-09)"
check "rejections in MongoDB (job $JOB)" 3 "$(mongo_q "db.import_rejections.countDocuments({importJobId: $JOB, lotCode: 'LOT-2611-09'})")"
check "raw log in MongoDB" 1 "$(mongo_q "db.raw_logs.countDocuments({importJobId: $JOB})")"

echo "== 2. GET /api/imports/$JOB"
curl -s -o "$TMP/body.json" "$BASE/api/imports/$JOB"
check "status / counts" "COMPLETED_WITH_REJECTIONS 156 3" "$(field "f\"{d['status']} {d['acceptedRows']} {d['rejectedRows']}\"")"
check "summary" "COORDINATE_OUT_OF_RANGE=1 DUPLICATE_DIE=1 MISSING_BIN=1" \
      "$(field "' '.join(f\"{s['reason']}={s['count']}\" for s in d['rejectionSummary'])")"

echo "== 3. same CSV again"
check "HTTP" 409 "$(upload "$SAMPLE")"
check "error / job status" "LOT_ALREADY_EXISTS FAILED" "$(field "d['error'] + ' ' + d['importJob']['status']")"
check "dies unchanged" 156 "$(dies LOT-2611-09)"

echo "== 4. CSV missing bin_code (structural error)"
LOTS_BEFORE=$(psql_q "SELECT count(*) FROM lots")
cut -d, -f1-5,7,8 "$SAMPLE" | sed '1!s/^LOT-2611-09/LOT-2611-90/' > "$TMP/missing_bin_code.csv"
check "HTTP" 400 "$(upload "$TMP/missing_bin_code.csv")"
check "error / job status" "MISSING_COLUMNS FAILED" "$(field "d['error'] + ' ' + d['importJob']['status']")"
check "no new lot" "$LOTS_BEFORE" "$(psql_q "SELECT count(*) FROM lots")"
check "no LOT-2611-90 dies" 0 "$(dies LOT-2611-90)"

echo "== 5. new lot is visible to the dashboard API"
LOT_ID=$(psql_q "SELECT id FROM lots WHERE lot_code='LOT-2611-09'")
curl -s -o "$TMP/body.json" "$BASE/api/dashboard/yield-trend?lotId=$LOT_ID"
check "yield-trend points" 1 "$(field "len(d)")"
check "yield-trend dies" 156 "$(field "d[0]['totalDies']")"

exit $fail
