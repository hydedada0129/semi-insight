from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)
PRODUCTS = {"SI-PMIC-A1": {"gridX": 14, "gridY": 14}}
HEADER = "lot_code,product_code,wafer_no,die_x,die_y,bin_code,bin_name,tested_at"


def test_clean_returns_accepted_rejected_and_summary():
    text = "\n".join([
        HEADER,
        "LOT-T-1,SI-PMIC-A1,1,7,7,1,PASS,2026-11-18T08:00:00Z",
        "LOT-T-1,SI-PMIC-A1,1,99,99,2,OPEN,2026-11-18T08:00:00Z",
    ])
    res = client.post("/etl/clean", json={"fileName": "t.csv", "csv": text, "products": PRODUCTS})

    assert res.status_code == 200
    body = res.json()
    assert body["lotCode"] == "LOT-T-1"
    assert (body["totalRows"], body["acceptedCount"], body["rejectedCount"]) == (2, 1, 1)
    assert body["rejected"][0]["rowNumber"] == 3
    assert body["rejected"][0]["raw"]["die_x"] == "99"
    assert body["rejectedSummary"] == {"COORDINATE_OUT_OF_RANGE": 1}


def test_structural_error_is_422_with_error_code():
    res = client.post("/etl/clean", json={"csv": "lot_code,wafer_no\nLOT-T-1,1\n", "products": PRODUCTS})

    assert res.status_code == 422
    assert res.json()["error"] == "MISSING_COLUMNS"


def test_malformed_request_is_rejected():
    res = client.post("/etl/clean", json={"products": PRODUCTS})
    assert res.status_code == 422
