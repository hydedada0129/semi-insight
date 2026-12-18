-- SemiInsight PostgreSQL schema (Day 1 skeleton).
-- Structured, query-friendly results. Raw logs/events live in MongoDB.

CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    display_name  VARCHAR(128) NOT NULL,
    role          VARCHAR(32)  NOT NULL CHECK (role IN ('ADMIN', 'ENGINEER', 'VIEWER')),
    -- Placeholder only. Real auth (JWT/RBAC) is out of scope for Day 1.
    password_hash VARCHAR(255) NOT NULL DEFAULT 'DISABLED',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE products (
    id            BIGSERIAL PRIMARY KEY,
    product_code  VARCHAR(32)  NOT NULL UNIQUE,
    name          VARCHAR(128) NOT NULL,
    technology    VARCHAR(32)  NOT NULL,
    -- Die grid used by the wafer map (dies outside the circular wafer are skipped).
    die_grid_x    INT          NOT NULL CHECK (die_grid_x > 0),
    die_grid_y    INT          NOT NULL CHECK (die_grid_y > 0),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE import_jobs (
    id             BIGSERIAL PRIMARY KEY,
    file_name      VARCHAR(255) NOT NULL,
    -- PROCESSING -> COMPLETED | COMPLETED_WITH_REJECTIONS | FAILED (see docs/api-contract.md)
    status         VARCHAR(32)  NOT NULL
                   CHECK (status IN ('PROCESSING', 'COMPLETED', 'COMPLETED_WITH_REJECTIONS', 'FAILED')),
    -- Lot code read from the CSV; NULL when the file was rejected before a lot could be identified.
    lot_code       VARCHAR(32),
    submitted_by   BIGINT       REFERENCES users(id),
    total_rows     INT          NOT NULL DEFAULT 0,
    accepted_rows  INT          NOT NULL DEFAULT 0,
    rejected_rows  INT          NOT NULL DEFAULT 0,
    error_code     VARCHAR(48),
    error_message  TEXT,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    finished_at    TIMESTAMPTZ
);

CREATE TABLE lots (
    id             BIGSERIAL PRIMARY KEY,
    lot_code       VARCHAR(32)  NOT NULL UNIQUE,
    product_id     BIGINT       NOT NULL REFERENCES products(id),
    import_job_id  BIGINT       REFERENCES import_jobs(id),
    tested_at      TIMESTAMPTZ  NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE wafers (
    id            BIGSERIAL PRIMARY KEY,
    lot_id        BIGINT      NOT NULL REFERENCES lots(id) ON DELETE CASCADE,
    wafer_no      INT         NOT NULL CHECK (wafer_no BETWEEN 1 AND 25),
    tested_at     TIMESTAMPTZ NOT NULL,
    UNIQUE (lot_id, wafer_no)
);

-- One row per die. bin_code 1 = pass; others = failure categories.
CREATE TABLE test_results (
    id          BIGSERIAL PRIMARY KEY,
    wafer_id    BIGINT      NOT NULL REFERENCES wafers(id) ON DELETE CASCADE,
    die_x       INT         NOT NULL,
    die_y       INT         NOT NULL,
    bin_code    INT         NOT NULL,
    bin_name    VARCHAR(32) NOT NULL,
    passed      BOOLEAN     NOT NULL,
    tested_at   TIMESTAMPTZ NOT NULL,
    UNIQUE (wafer_id, die_x, die_y)
);

CREATE INDEX idx_lots_tested_at        ON lots (tested_at);
CREATE INDEX idx_wafers_lot            ON wafers (lot_id);
CREATE INDEX idx_test_results_wafer    ON test_results (wafer_id);
CREATE INDEX idx_test_results_bin      ON test_results (bin_code);
