"""SemiInsight data-service: Python ETL (pandas) behind a small FastAPI app.

Day 1 scope: health endpoint only. The ETL endpoint (CSV clean + yield/bin
calculation, called by the Spring Boot backend) is planned for Day 2.
"""

from datetime import datetime, timezone

import pandas as pd
from fastapi import FastAPI

SERVICE_NAME = "semiinsight-data-service"
VERSION = "0.1.0"

app = FastAPI(title="SemiInsight Data Service", version=VERSION)


@app.get("/health")
def health() -> dict:
    """Liveness check. Does not touch databases (kept dependency-free on Day 1)."""
    return {
        "status": "UP",
        "service": SERVICE_NAME,
        "version": VERSION,
        "pandas": pd.__version__,
        "time": datetime.now(timezone.utc).isoformat(),
    }
