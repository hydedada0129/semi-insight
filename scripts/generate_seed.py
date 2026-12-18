#!/usr/bin/env python3
"""Generate deterministic, fully synthetic seed data for SemiInsight.

All data here is simulated (fixed random seed) — no real semiconductor or
personal data. Re-running produces byte-identical output.

Outputs:
  db/postgres/init/02-seed.sql      products, lots, wafers, test_results, import_jobs, users
  db/mongo/init/01-seed.js          raw_logs, import_events, anomaly_events
  data/sample/test_results_sample.csv   an *unimported* lot for future upload/ETL tests

Usage:  python3 scripts/generate_seed.py
"""

from __future__ import annotations

import csv
import json
import random
from datetime import datetime, timedelta, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PG_SEED = ROOT / "db" / "postgres" / "init" / "02-seed.sql"
MONGO_SEED = ROOT / "db" / "mongo" / "init" / "01-seed.js"
SAMPLE_CSV = ROOT / "data" / "sample" / "test_results_sample.csv"

SEED = 20261214
WAFERS_PER_LOT = 3
BASE_TIME = datetime(2026, 11, 2, 8, 0, tzinfo=timezone.utc)

USERS = [
    # (id, username, display_name, role) — fictional accounts, auth disabled.
    (1, "admin", "Demo Admin", "ADMIN"),
    (2, "engineer", "Demo Engineer", "ENGINEER"),
    (3, "viewer", "Demo Viewer", "VIEWER"),
]

PRODUCTS = [
    # (id, code, name, technology, grid_x, grid_y)
    (1, "SI-PMIC-A1", "Demo Power Management IC", "180nm-BCD", 14, 14),
    (2, "SI-MCU-B2", "Demo Microcontroller", "40nm-LP", 12, 12),
]

BINS = {
    1: "PASS",
    2: "OPEN",
    3: "SHORT",
    4: "LEAKAGE",
    5: "VTH_SHIFT",
    6: "IDDQ_FAIL",
    7: "EDGE_DEFECT",
}
# Relative weights of failure bins (shapes the Pareto chart).
FAIL_WEIGHTS = {2: 30, 3: 12, 4: 22, 5: 8, 6: 18, 7: 10}

# (lot_id, lot_code, product_id, day_offset, base_fail_rate, excursion)
LOTS = [
    (1, "LOT-2611-01", 1, 0, 0.06, None),
    (2, "LOT-2611-02", 2, 2, 0.08, None),
    (3, "LOT-2611-03", 1, 4, 0.05, None),
    (4, "LOT-2611-04", 2, 6, 0.09, None),
    (5, "LOT-2611-05", 1, 8, 0.07, "EDGE_RING"),  # yield excursion -> anomaly
    (6, "LOT-2611-06", 2, 10, 0.07, None),
    (7, "LOT-2611-07", 1, 12, 0.05, None),
    (8, "LOT-2611-08", 2, 14, 0.10, None),
]


def iso(dt: datetime) -> str:
    return dt.strftime("%Y-%m-%dT%H:%M:%SZ")


def die_coords(grid_x: int, grid_y: int) -> list[tuple[int, int, float]]:
    """Dies inside the circular wafer; returns (x, y, normalized radius 0..1)."""
    cx, cy = (grid_x - 1) / 2, (grid_y - 1) / 2
    radius = min(grid_x, grid_y) / 2
    out = []
    for y in range(grid_y):
        for x in range(grid_x):
            r = ((x - cx) ** 2 + (y - cy) ** 2) ** 0.5 / radius
            if r <= 1.0:
                out.append((x, y, r))
    return out


def pick_fail_bin(rng: random.Random) -> int:
    codes = list(FAIL_WEIGHTS)
    return rng.choices(codes, weights=[FAIL_WEIGHTS[c] for c in codes])[0]


def simulate_wafer(rng: random.Random, grid_x: int, grid_y: int,
                   fail_rate: float, excursion: str | None) -> list[tuple[int, int, int]]:
    dies = []
    for x, y, r in die_coords(grid_x, grid_y):
        p = fail_rate * (1.8 if r > 0.85 else 1.0)  # edge dies fail more
        if excursion == "EDGE_RING" and r > 0.75:
            p += 0.35
        if rng.random() < p:
            code = 7 if (excursion == "EDGE_RING" and r > 0.75 and rng.random() < 0.7) else pick_fail_bin(rng)
        else:
            code = 1
        dies.append((x, y, code))
    return dies


def sql_str(v: object) -> str:
    if v is None:
        return "NULL"
    if isinstance(v, bool):
        return "TRUE" if v else "FALSE"
    if isinstance(v, (int, float)):
        return str(v)
    return "'" + str(v).replace("'", "''") + "'"


def values_block(rows: list[tuple]) -> str:
    return ",\n".join("  (" + ", ".join(sql_str(v) for v in row) + ")" for row in rows)


def main() -> None:
    rng = random.Random(SEED)
    products = {p[0]: p for p in PRODUCTS}

    import_jobs, lots, wafers, results = [], [], [], []
    raw_logs, import_events, anomaly_events = [], [], []
    lot_yields: dict[int, float] = {}
    wafer_id = 0
    result_id = 0

    for lot_id, lot_code, product_id, day, fail_rate, excursion in LOTS:
        _, product_code, _, _, gx, gy = products[product_id]
        lot_time = BASE_TIME + timedelta(days=day)
        job_id = lot_id  # one successful import job per lot
        lot_pass = lot_total = 0

        for wafer_no in range(1, WAFERS_PER_LOT + 1):
            wafer_id += 1
            w_time = lot_time + timedelta(minutes=40 * (wafer_no - 1))
            wafers.append((wafer_id, lot_id, wafer_no, iso(w_time)))
            dies = simulate_wafer(rng, gx, gy, fail_rate, excursion)
            w_pass = 0
            for i, (x, y, code) in enumerate(dies):
                result_id += 1
                t = w_time + timedelta(seconds=2 * i)
                results.append((result_id, wafer_id, x, y, code, BINS[code], code == 1, iso(t)))
                w_pass += code == 1
            lot_pass += w_pass
            lot_total += len(dies)
            w_yield = round(100 * w_pass / len(dies), 2)

            # Raw tester log (summary lines) for this wafer.
            raw_logs.append({
                "lotId": lot_id, "lotCode": lot_code, "waferNo": wafer_no,
                "importJobId": job_id, "source": "SIM-ATE-01", "format": "ATE_TEXT_V1",
                "receivedAt": iso(w_time + timedelta(hours=1)),
                "lines": [
                    f"{iso(w_time)} START lot={lot_code} wafer={wafer_no:02d} product={product_code}",
                    f"{iso(w_time)} PROBECARD PC-{product_id:02d} TEMP=25C",
                    f"{iso(w_time + timedelta(seconds=2 * len(dies)))} END dies={len(dies)} pass={w_pass} yield={w_yield}%",
                ],
            })
            if excursion and wafer_no == 1:
                anomaly_events.append({
                    "type": "SPATIAL_PATTERN", "severity": "MEDIUM", "pattern": excursion,
                    "lotId": lot_id, "lotCode": lot_code, "waferId": wafer_id, "waferNo": wafer_no,
                    "detectedAt": iso(w_time + timedelta(hours=2)), "detector": "rule:edge-ring-v0",
                    "message": f"Edge-ring failure cluster on wafer {wafer_no:02d} (yield {w_yield}%)",
                })

        lot_yield = round(100 * lot_pass / lot_total, 2)
        lot_yields[lot_id] = lot_yield
        lots.append((lot_id, lot_code, product_id, job_id, iso(lot_time)))
        done = lot_time + timedelta(hours=1, minutes=5)
        import_jobs.append((job_id, f"{lot_code.lower()}_results.csv", "COMPLETED", lot_code, 2,
                            lot_total, lot_total, 0, None, None, iso(lot_time + timedelta(hours=1)), iso(done)))
        for i, (stage, msg) in enumerate([
            ("RECEIVED", "File uploaded"),
            ("VALIDATED", "Header and permissions OK"),
            ("ETL_STARTED", "Data service cleaning started"),
            ("ETL_COMPLETED", f"{lot_total} rows accepted, 0 rejected, yield {lot_yield}%"),
        ]):
            import_events.append({
                "importJobId": job_id, "lotCode": lot_code, "stage": stage, "message": msg,
                "at": iso(lot_time + timedelta(hours=1, minutes=i)),
            })

    # Lot-level yield drop anomaly (compare with average of other lots of the same product).
    for lot_id, lot_code, product_id, _, _, excursion in LOTS:
        if not excursion:
            continue
        peers = [lot_yields[l[0]] for l in LOTS if l[2] == product_id and l[0] != lot_id]
        baseline = round(sum(peers) / len(peers), 2)
        anomaly_events.append({
            "type": "YIELD_DROP", "severity": "HIGH", "lotId": lot_id, "lotCode": lot_code,
            "detectedAt": iso(BASE_TIME + timedelta(days=dict((l[0], l[3]) for l in LOTS)[lot_id], hours=3)),
            "detector": "rule:yield-below-baseline-v0",
            "yield": lot_yields[lot_id], "baselineYield": baseline,
            "message": f"Lot yield {lot_yields[lot_id]}% vs product baseline {baseline}%",
        })

    # One failed import (bad header) — no lot created.
    failed_id = len(LOTS) + 1
    failed_at = BASE_TIME + timedelta(days=15, hours=1)
    import_jobs.append((failed_id, "lot-2611-xx_bad_header.csv", "FAILED", None, 2, 0, 0, 0,
                        "MISSING_COLUMNS", "Missing required column: bin_code",
                        iso(failed_at), iso(failed_at + timedelta(seconds=3))))
    for i, (stage, msg) in enumerate([
        ("RECEIVED", "File uploaded"),
        ("VALIDATION_FAILED", "Missing required column: bin_code"),
    ]):
        import_events.append({"importJobId": failed_id, "lotCode": None, "stage": stage,
                              "message": msg, "at": iso(failed_at + timedelta(seconds=i))})

    write_sql(import_jobs, lots, wafers, results)
    write_mongo(raw_logs, import_events, anomaly_events)
    write_sample_csv(rng)

    print(f"users={len(USERS)} products={len(PRODUCTS)} import_jobs={len(import_jobs)} "
          f"lots={len(lots)} wafers={len(wafers)} test_results={len(results)}")
    print(f"raw_logs={len(raw_logs)} import_events={len(import_events)} anomaly_events={len(anomaly_events)}")
    print("lot yields:", lot_yields)


def write_sql(import_jobs, lots, wafers, results) -> None:
    parts = [
        "-- GENERATED by scripts/generate_seed.py — do not edit by hand.",
        "-- Fully synthetic demo data (no real semiconductor or personal data).",
        "BEGIN;",
        "",
        "INSERT INTO users (id, username, display_name, role) VALUES\n"
        + values_block(USERS) + ";",
        "",
        "INSERT INTO products (id, product_code, name, technology, die_grid_x, die_grid_y) VALUES\n"
        + values_block(PRODUCTS) + ";",
        "",
        "INSERT INTO import_jobs (id, file_name, status, lot_code, submitted_by, total_rows, accepted_rows, "
        "rejected_rows, error_code, error_message, created_at, finished_at) VALUES\n" + values_block(import_jobs) + ";",
        "",
        "INSERT INTO lots (id, lot_code, product_id, import_job_id, tested_at) VALUES\n"
        + values_block(lots) + ";",
        "",
        "INSERT INTO wafers (id, lot_id, wafer_no, tested_at) VALUES\n" + values_block(wafers) + ";",
        "",
    ]
    for i in range(0, len(results), 500):
        parts.append("INSERT INTO test_results (id, wafer_id, die_x, die_y, bin_code, bin_name, passed, tested_at) VALUES\n"
                     + values_block(results[i:i + 500]) + ";")
        parts.append("")
    for table in ("users", "products", "import_jobs", "lots", "wafers", "test_results"):
        parts.append(f"SELECT setval(pg_get_serial_sequence('{table}', 'id'), (SELECT max(id) FROM {table}));")
    parts += ["", "COMMIT;", ""]
    PG_SEED.write_text("\n".join(parts))


def write_mongo(raw_logs, import_events, anomaly_events) -> None:
    def docs(items):
        # Convert *At ISO strings to Date objects in the shell script.
        return json.dumps(items, indent=2)

    js = f"""// GENERATED by scripts/generate_seed.py — do not edit by hand.
// Fully synthetic demo data. Runs once via /docker-entrypoint-initdb.d against MONGO_INITDB_DATABASE.
function withDates(docs) {{
  return docs.map(d => {{
    for (const k of Object.keys(d)) {{
      if ((k === 'at' || k.endsWith('At')) && typeof d[k] === 'string') d[k] = new Date(d[k]);
    }}
    return d;
  }});
}}

db.raw_logs.insertMany(withDates({docs(raw_logs)}));
db.raw_logs.createIndex({{ lotId: 1, waferNo: 1 }});

db.import_events.insertMany(withDates({docs(import_events)}));
db.import_events.createIndex({{ importJobId: 1, at: 1 }});

db.anomaly_events.insertMany(withDates({docs(anomaly_events)}));
db.anomaly_events.createIndex({{ lotId: 1, detectedAt: -1 }});

// Filled by CSV imports (no seed rows): rejected rows with reason and raw content.
db.createCollection('import_rejections');
db.import_rejections.createIndex({{ importJobId: 1, rowNumber: 1 }});
"""
    MONGO_SEED.write_text(js)


def write_sample_csv(rng: random.Random) -> None:
    """A not-yet-imported lot with a few intentionally dirty rows for future ETL tests."""
    lot_time = BASE_TIME + timedelta(days=16)
    _, product_code, _, _, gx, gy = PRODUCTS[0]
    rows = []
    for i, (x, y, code) in enumerate(simulate_wafer(rng, gx, gy, 0.07, None)):
        rows.append(["LOT-2611-09", product_code, 1, x, y, code, BINS[code], iso(lot_time + timedelta(seconds=2 * i))])
    # Dirty rows (documented in README): duplicate die, missing bin, off-wafer coordinate.
    rows.append(list(rows[0]))
    rows.append(["LOT-2611-09", product_code, 1, 7, 7, "", "", iso(lot_time)])
    rows.append(["LOT-2611-09", product_code, 1, 99, 99, 2, "OPEN", iso(lot_time)])
    SAMPLE_CSV.parent.mkdir(parents=True, exist_ok=True)
    with SAMPLE_CSV.open("w", newline="") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["lot_code", "product_code", "wafer_no", "die_x", "die_y", "bin_code", "bin_name", "tested_at"])
        w.writerows(rows)


if __name__ == "__main__":
    main()
