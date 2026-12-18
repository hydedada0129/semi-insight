"""SemiInsight data-service: Python ETL (pandas) behind a small FastAPI app.

Internal service: only the Spring Boot backend calls it. It never touches a database;
the backend passes in the product catalog and writes the cleaned result itself.
"""

from datetime import datetime, timezone

import pandas as pd
from fastapi import FastAPI
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from .etl import ProductGrid, StructuralError, clean_csv

SERVICE_NAME = "semiinsight-data-service"
VERSION = "0.3.0"

app = FastAPI(title="SemiInsight Data Service", version=VERSION)


class ProductGridIn(BaseModel):
    gridX: int = Field(gt=0)
    gridY: int = Field(gt=0)


class CleanRequest(BaseModel):
    fileName: str | None = None
    csv: str
    products: dict[str, ProductGridIn]


@app.get("/health")
def health() -> dict:
    """Liveness check. Does not touch databases."""
    return {
        "status": "UP",
        "service": SERVICE_NAME,
        "version": VERSION,
        "pandas": pd.__version__,
        "time": datetime.now(timezone.utc).isoformat(),
    }


@app.post("/etl/clean")
def clean(req: CleanRequest):
    """Validate and clean one CSV. 200 = accepted + rejected rows; 422 = structural error (reject the file)."""
    products = {code: ProductGrid(p.gridX, p.gridY) for code, p in req.products.items()}
    try:
        result = clean_csv(req.csv, products)
    except StructuralError as e:
        return JSONResponse(status_code=422, content={"error": e.code, "message": e.message})
    return result.to_dict()
