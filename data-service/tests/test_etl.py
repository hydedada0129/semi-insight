"""Cleaning rules: structural errors reject the file, row errors reject only that row."""

from pathlib import Path

import pytest

from app.etl import ProductGrid, StructuralError, clean_csv

PRODUCTS = {"SI-PMIC-A1": ProductGrid(14, 14), "SI-MCU-B2": ProductGrid(12, 12)}
HEADER = "lot_code,product_code,wafer_no,die_x,die_y,bin_code,bin_name,tested_at"
SAMPLE = Path(__file__).resolve().parents[2] / "data" / "sample" / "test_results_sample.csv"


def csv(*rows: str, header: str = HEADER) -> str:
    return "\n".join([header, *rows]) + "\n"


def row(wafer="1", x="7", y="7", code="1", name="PASS", ts="2026-11-18T08:00:00Z",
        lot="LOT-T-1", product="SI-PMIC-A1") -> str:
    return ",".join([lot, product, wafer, x, y, code, name, ts])


def reasons(result) -> list[tuple[int, str]]:
    return [(r["rowNumber"], r["reason"]) for r in result.rejected]


# ---------------------------------------------------------------- clean file

def test_clean_file_is_fully_accepted():
    result = clean_csv(csv(row(), row(x="6", code="2", name="OPEN"), row(wafer="2")), PRODUCTS)

    assert (result.lot_code, result.product_code) == ("LOT-T-1", "SI-PMIC-A1")
    assert result.total_rows == 3 and len(result.accepted) == 3 and result.rejected == []
    first = result.accepted[0]
    assert first == {"waferNo": 1, "dieX": 7, "dieY": 7, "binCode": 1, "binName": "PASS",
                     "passed": True, "testedAt": "2026-11-18T08:00:00Z"}
    assert result.accepted[1]["passed"] is False


def test_whitespace_bom_and_column_order_are_tolerated():
    header = "tested_at,lot_code,product_code,wafer_no,die_x,die_y,bin_code,bin_name"
    text = "\ufeff" + csv(" 2026-11-18T08:00:00Z , LOT-T-1 ,SI-PMIC-A1, 1 ,7,7,1,PASS", header=header)
    result = clean_csv(text, PRODUCTS)
    assert len(result.accepted) == 1 and result.lot_code == "LOT-T-1"


# ---------------------------------------------------------------- structural errors (whole file)

@pytest.mark.parametrize("text, code", [
    ("", "EMPTY_FILE"),
    ("   \n", "EMPTY_FILE"),
    (HEADER + "\n", "EMPTY_FILE"),
    (csv("LOT-T-1,SI-PMIC-A1,1,7,7,PASS,2026-11-18T08:00:00Z", header=HEADER.replace(",bin_code", "")),
     "MISSING_COLUMNS"),
    (csv(row(), row(lot="LOT-T-2")), "INCONSISTENT_LOT"),
    (csv(row(), row(lot="")), "INCONSISTENT_LOT"),
    (csv(row(), row(product="SI-MCU-B2")), "INCONSISTENT_PRODUCT"),
    (csv(row(product="NOPE")), "UNKNOWN_PRODUCT"),
    (csv(row(lot="L" * 33)), "INVALID_LOT_CODE"),
    (csv(row() + ",extra,columns"), "INVALID_CSV"),            # surplus fields on the first row
    (csv(row(), row(x="6") + ",extra"), "INVALID_CSV"),        # surplus fields on a later row
])
def test_structural_errors_reject_the_whole_file(text, code):
    with pytest.raises(StructuralError) as e:
        clean_csv(text, PRODUCTS)
    assert e.value.code == code


def test_missing_columns_are_named():
    with pytest.raises(StructuralError) as e:
        clean_csv(csv(header="lot_code,product_code,wafer_no"), PRODUCTS)
    assert "die_x" in e.value.message and "tested_at" in e.value.message


# ---------------------------------------------------------------- row errors (partial import)

@pytest.mark.parametrize("bad_row, reason", [
    (row(wafer="0"), "INVALID_WAFER_NO"),
    (row(wafer="26"), "INVALID_WAFER_NO"),
    (row(wafer="W1"), "INVALID_WAFER_NO"),
    (row(x="-1"), "INVALID_COORDINATE"),
    (row(y="1.5"), "INVALID_COORDINATE"),
    (row(x="99", y="99"), "COORDINATE_OUT_OF_RANGE"),
    (row(x="0", y="0"), "COORDINATE_OUT_OF_RANGE"),      # inside the grid, outside the circle
    (row(code="", name=""), "MISSING_BIN"),
    (row(name=""), "MISSING_BIN"),
    (row(code="x"), "INVALID_BIN"),
    (row(code="1", name="OPEN"), "INVALID_BIN"),
    (row(code="2", name="PASS"), "INVALID_BIN"),
    (row(ts="18/11/2026"), "INVALID_TESTED_AT"),
    (row(ts=""), "INVALID_TESTED_AT"),
])
def test_bad_row_is_rejected_and_the_rest_accepted(bad_row, reason):
    result = clean_csv(csv(row(x="6"), bad_row, row(x="8")), PRODUCTS)

    assert reasons(result) == [(3, reason)]
    assert len(result.accepted) == 2
    assert result.rejected[0]["message"]


def test_first_failing_rule_wins():
    # bad wafer AND missing bin: reported once, as the earlier rule
    result = clean_csv(csv(row(wafer="0", code="", name="")), PRODUCTS)
    assert reasons(result) == [(2, "INVALID_WAFER_NO")]


def test_duplicate_die_keeps_the_first_occurrence():
    result = clean_csv(csv(row(), row(x="6"), row(code="3", name="SHORT"), row(wafer="2")), PRODUCTS)

    assert reasons(result) == [(4, "DUPLICATE_DIE")]
    assert "row 2" in result.rejected[0]["message"]
    kept = [a for a in result.accepted if (a["waferNo"], a["dieX"], a["dieY"]) == (1, 7, 7)]
    assert kept == [result.accepted[0]] and kept[0]["binName"] == "PASS"


def test_invalid_row_does_not_count_as_first_occurrence_of_a_duplicate():
    # row 2 is rejected (missing bin), so row 3 with the same die is the first valid one
    result = clean_csv(csv(row(code="", name=""), row()), PRODUCTS)
    assert reasons(result) == [(2, "MISSING_BIN")]
    assert len(result.accepted) == 1


def test_rejected_row_keeps_the_raw_content():
    result = clean_csv(csv(row(x=" 99", y="99")), PRODUCTS)
    assert result.rejected[0]["raw"]["die_x"] == " 99"
    assert set(result.rejected[0]["raw"]) == set(HEADER.split(","))


def test_all_rows_rejected_is_not_a_structural_error():
    result = clean_csv(csv(row(wafer="0"), row(x="99")), PRODUCTS)
    assert result.accepted == [] and len(result.rejected) == 2


# ---------------------------------------------------------------- the repository's sample file

def test_sample_csv_has_exactly_the_three_documented_dirty_rows():
    result = clean_csv(SAMPLE.read_text(), PRODUCTS)

    assert result.lot_code == "LOT-2611-09"
    assert result.total_rows == 159
    assert len(result.accepted) == 156
    assert reasons(result) == [(158, "DUPLICATE_DIE"), (159, "MISSING_BIN"), (160, "COORDINATE_OUT_OF_RANGE")]
    assert result.rejected_summary == {"COORDINATE_OUT_OF_RANGE": 1, "DUPLICATE_DIE": 1, "MISSING_BIN": 1}
