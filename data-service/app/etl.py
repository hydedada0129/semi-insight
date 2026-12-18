"""CSV cleaning for die-level test results (pandas). Pure function: no I/O, no database.

Two kinds of problems, handled differently:

* Structural errors make the whole file untrustworthy (missing columns, empty file,
  mixed lots / products, unknown product). They raise StructuralError and nothing is imported.
* Row errors affect one row only (bad wafer number, coordinate, bin, timestamp, duplicate die).
  That row is rejected with a reason; the other rows are still accepted.

Rule order and reason codes are documented in docs/api-contract.md (POST /api/imports).
"""

from __future__ import annotations

import io
import warnings
from collections.abc import Mapping
from dataclasses import dataclass, field

import pandas as pd

REQUIRED_COLUMNS = (
    "lot_code", "product_code", "wafer_no", "die_x", "die_y", "bin_code", "bin_name", "tested_at",
)
MAX_WAFER_NO = 25          # matches the CHECK constraint on wafers.wafer_no
MAX_CODE_LENGTH = 32       # lots.lot_code / test_results.bin_name are VARCHAR(32)
PASS_BIN_CODE = 1
PASS_BIN_NAME = "PASS"
FIRST_DATA_LINE = 2        # line 1 is the header


class StructuralError(Exception):
    """The file as a whole is unusable; nothing from it may be imported."""

    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


@dataclass(frozen=True)
class ProductGrid:
    grid_x: int
    grid_y: int


@dataclass
class CleanResult:
    lot_code: str
    product_code: str
    total_rows: int
    accepted: list[dict] = field(default_factory=list)
    rejected: list[dict] = field(default_factory=list)

    @property
    def rejected_summary(self) -> dict[str, int]:
        summary: dict[str, int] = {}
        for row in self.rejected:
            summary[row["reason"]] = summary.get(row["reason"], 0) + 1
        return dict(sorted(summary.items()))

    def to_dict(self) -> dict:
        return {
            "lotCode": self.lot_code,
            "productCode": self.product_code,
            "totalRows": self.total_rows,
            "acceptedCount": len(self.accepted),
            "rejectedCount": len(self.rejected),
            "accepted": self.accepted,
            "rejected": self.rejected,
            "rejectedSummary": self.rejected_summary,
        }


def clean_csv(csv_text: str, products: Mapping[str, ProductGrid]) -> CleanResult:
    raw = _parse(csv_text)
    df = raw[list(REQUIRED_COLUMNS)].apply(lambda col: col.str.strip())

    lot_code = _single_value(df, "lot_code", "INCONSISTENT_LOT")
    if len(lot_code) > MAX_CODE_LENGTH:
        raise StructuralError("INVALID_LOT_CODE", f"lot_code is longer than {MAX_CODE_LENGTH} characters")
    product_code = _single_value(df, "product_code", "INCONSISTENT_PRODUCT")
    grid = products.get(product_code)
    if grid is None:
        raise StructuralError("UNKNOWN_PRODUCT", f"product_code '{product_code}' is not a known product")

    rejections = _RowRejections(df.index)

    # 1. wafer number
    wafer_no = _to_int(df["wafer_no"])
    rejections.flag(~wafer_no.between(1, MAX_WAFER_NO), "INVALID_WAFER_NO",
                    lambda i: f"wafer_no '{df.at[i, 'wafer_no']}' is not an integer between 1 and {MAX_WAFER_NO}")

    # 2. coordinates are non-negative integers
    x, y = _to_int(df["die_x"]), _to_int(df["die_y"])
    rejections.flag(x.isna() | y.isna(), "INVALID_COORDINATE",
                    lambda i: f"die_x / die_y must be non-negative integers (got '{df.at[i, 'die_x']}', "
                              f"'{df.at[i, 'die_y']}')")

    # 3. coordinates inside the product's die grid and the circular wafer
    in_grid = (x < grid.grid_x) & (y < grid.grid_y)
    rejections.flag(~in_grid, "COORDINATE_OUT_OF_RANGE",
                    lambda i: f"die ({x[i]}, {y[i]}) is outside the {grid.grid_x}x{grid.grid_y} die grid")
    rejections.flag(~_on_wafer(x, y, grid), "COORDINATE_OUT_OF_RANGE",
                    lambda i: f"die ({x[i]}, {y[i]}) lies outside the circular wafer")

    # 4./5. bin present and consistent (bin 1 == PASS)
    rejections.flag((df["bin_code"] == "") | (df["bin_name"] == ""), "MISSING_BIN",
                    lambda i: "bin_code and bin_name are required")
    bin_code = _to_int(df["bin_code"])
    is_pass_code = bin_code == PASS_BIN_CODE
    is_pass_name = df["bin_name"].str.upper() == PASS_BIN_NAME
    bad_bin = (bin_code.isna() | (bin_code < 1) | (is_pass_code != is_pass_name)
               | (df["bin_name"].str.len() > MAX_CODE_LENGTH))
    rejections.flag(bad_bin, "INVALID_BIN",
                    lambda i: f"bin_code '{df.at[i, 'bin_code']}' / bin_name '{df.at[i, 'bin_name']}' is not a "
                              f"valid bin (bin 1 must be {PASS_BIN_NAME})")

    # 6. timestamp (ISO-8601; no zone means UTC)
    tested_at = pd.to_datetime(df["tested_at"], format="ISO8601", utc=True, errors="coerce")
    rejections.flag(tested_at.isna(), "INVALID_TESTED_AT",
                    lambda i: f"tested_at '{df.at[i, 'tested_at']}' is not an ISO-8601 timestamp")

    # 7. duplicate die among the rows still valid: keep the first, reject the rest
    keys = pd.DataFrame({"w": wafer_no, "x": x, "y": y})[rejections.valid]
    first_index = keys.reset_index().groupby(["w", "x", "y"])["index"].transform("first")
    first_index.index = keys.index
    is_duplicate = pd.Series(keys.index != first_index.to_numpy(), index=keys.index)
    rejections.flag(is_duplicate.reindex(df.index, fill_value=False), "DUPLICATE_DIE",
                    lambda i: f"die ({x[i]}, {y[i]}) on wafer {wafer_no[i]} already appears on row "
                              f"{first_index[i] + FIRST_DATA_LINE}")

    ok = rejections.valid
    accepted = pd.DataFrame({
        "waferNo": wafer_no[ok].astype(int),
        "dieX": x[ok].astype(int),
        "dieY": y[ok].astype(int),
        "binCode": bin_code[ok].astype(int),
        "binName": df.loc[ok, "bin_name"],
        "passed": is_pass_code[ok].astype(bool),
        "testedAt": tested_at[ok].dt.strftime("%Y-%m-%dT%H:%M:%SZ"),
    }).to_dict(orient="records")

    rejected = [
        {
            "rowNumber": int(i) + FIRST_DATA_LINE,
            "reason": rejections.reason[i],
            "message": rejections.message[i],
            "raw": raw.loc[i].to_dict(),   # original strings, every column, unstripped
        }
        for i in df.index[~ok]
    ]
    return CleanResult(lot_code, product_code, len(df), _native(accepted), rejected)


# ---------------------------------------------------------------- helpers

class _RowRejections:
    """First failing rule wins: a row that already has a reason is not re-flagged."""

    def __init__(self, index: pd.Index):
        self.reason = pd.Series("", index=index, dtype=object)
        self.message = pd.Series("", index=index, dtype=object)

    @property
    def valid(self) -> pd.Series:
        return self.reason == ""

    def flag(self, mask: pd.Series, code: str, message_for) -> None:
        mask = mask.fillna(True).astype(bool) & self.valid
        for i in mask.index[mask]:
            self.reason[i] = code
            self.message[i] = message_for(i)


def _parse(csv_text: str) -> pd.DataFrame:
    text = csv_text.lstrip("\ufeff")
    if not text.strip():
        raise StructuralError("EMPTY_FILE", "the file is empty")
    try:
        # index_col=False: never treat surplus fields as an index (that silently shifts columns).
        # A row with more fields than the header is a structural error, whichever row it is:
        # pandas raises ParserError for later rows but only warns for the first one.
        with warnings.catch_warnings():
            warnings.simplefilter("error", pd.errors.ParserWarning)
            df = pd.read_csv(io.StringIO(text), dtype=str, keep_default_na=False, index_col=False)
    except (pd.errors.ParserError, pd.errors.ParserWarning, pd.errors.EmptyDataError) as e:
        raise StructuralError("INVALID_CSV", f"cannot parse CSV: {e}") from e
    df.columns = [str(c).strip().lower() for c in df.columns]
    missing = [c for c in REQUIRED_COLUMNS if c not in df.columns]
    if missing:
        raise StructuralError("MISSING_COLUMNS", f"missing required columns: {', '.join(missing)}")
    if df.empty:
        raise StructuralError("EMPTY_FILE", "the file has a header but no data rows")
    # Short rows produce NaN; treat every missing cell as an empty string.
    return df.fillna("").astype(str).reset_index(drop=True)


def _single_value(df: pd.DataFrame, column: str, code: str) -> str:
    """Structural: every row must carry the same non-blank value (one lot / one product per file)."""
    blank = df.index[df[column] == ""]
    if len(blank):
        rows = ", ".join(str(i + FIRST_DATA_LINE) for i in blank[:5])
        raise StructuralError(code, f"{column} is blank on row(s) {rows}")
    values = list(dict.fromkeys(df[column]))
    if len(values) > 1:
        raise StructuralError(code, f"one file must contain one {column}; found {len(values)}: "
                                    f"{', '.join(values[:5])}")
    return values[0]


def _to_int(col: pd.Series) -> pd.Series:
    """Non-negative integer strings -> nullable Int64; anything else -> <NA>."""
    digits = col.str.fullmatch(r"\d{1,9}").fillna(False).astype(bool)
    return pd.to_numeric(col.where(digits), errors="coerce").astype("Int64")


def _on_wafer(x: pd.Series, y: pd.Series, grid: ProductGrid) -> pd.Series:
    """Same geometry as scripts/generate_seed.py: die centre within radius min(grid)/2 of the centre."""
    cx, cy = (grid.grid_x - 1) / 2, (grid.grid_y - 1) / 2
    radius = min(grid.grid_x, grid.grid_y) / 2
    r = (((x - cx) ** 2 + (y - cy) ** 2) ** 0.5) / radius
    return r <= 1.0 + 1e-9


def _native(records: list[dict]) -> list[dict]:
    """numpy / pandas scalars -> plain Python, so the result is JSON-serialisable."""
    return [{k: (v.item() if hasattr(v, "item") else v) for k, v in r.items()} for r in records]
