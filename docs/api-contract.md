# SemiInsight API contract

> 版本：v0.3（Day 3）。本檔是 API contract 的唯一來源，README 只放摘要並連到這裡。
> 每個 endpoint 都標了狀態：✅ 已實作並驗證　⬜ 草案，尚未實作

## 共通規則

- 所有 endpoint 都在 `/api` 下。前端只呼叫這裡列出的 backend API，不直接連資料庫，也不呼叫 data-service。
- JSON 欄位用 camelCase。時間用 ISO-8601 UTC（例：`2026-11-02T08:00:00Z`）；日期參數格式為 `YYYY-MM-DD`，**以 UTC 日期解讀**。
- `lotId`、`waferId` 是 PostgreSQL 的數字 id，可從 `GET /api/lots` 取得。
- 百分比一律是 0–100 的數字，四捨五入（HALF_UP）到小數 2 位。
- **良率 = 通過的 die 數 ÷ 總 die 數 × 100**（以 die 數加權，不是各 wafer 良率的平均）。
- 錯誤回應格式統一：

  ```json
  { "status": 400, "error": "INVALID_DATE_RANGE", "message": "from (2026-11-10) must not be after to (2026-11-01)", "path": "/api/dashboard/yield-trend" }
  ```

| error code | HTTP | 什麼時候發生 |
|---|---|---|
| `INVALID_DATE_RANGE` | 400 | `from` 晚於 `to` |
| `INVALID_DATE` | 400 | `from` / `to` 不是 `YYYY-MM-DD` 格式 |
| `INVALID_PARAMETER` | 400 | 參數型別錯誤，例如 `lotId=abc` |
| `MISSING_PARAMETER` | 400 | 缺少必填參數 |
| `LOT_NOT_FOUND` | 404 | 指定的 `lotId` 不存在 |
| `WAFER_NOT_FOUND` | 404 | 指定的 `waferId` 不存在 |
| `IMPORT_JOB_NOT_FOUND` | 404 | 指定的 import job 不存在 |
| `MISSING_FILE` / `INVALID_FILE_TYPE` | 400 | 沒有附檔 / 副檔名不是 `.csv`（不會建立 job） |
| `FILE_TOO_LARGE` | 413 | 檔案超過 5 MB（不會建立 job） |
| `EMPTY_FILE` / `INVALID_CSV` / `MISSING_COLUMNS` / `INCONSISTENT_LOT` / `INCONSISTENT_PRODUCT` / `UNKNOWN_PRODUCT` / `INVALID_LOT_CODE` | 400 | CSV **結構錯誤**，整份拒絕（job → `FAILED`） |
| `NO_VALID_ROWS` | 400 | 結構正確，但每一列都被拒絕（job → `FAILED`） |
| `LOT_ALREADY_EXISTS` | 409 | CSV 的 lot code 已存在（job → `FAILED`，不寫任何 die） |
| `DATA_SERVICE_UNAVAILABLE` / `DATA_SERVICE_ERROR` | 502 | Python data-service 無回應或回應異常（job → `FAILED`） |
| `AUDIT_WRITE_FAILED` / `DB_WRITE_FAILED` | 500 | 寫入 MongoDB / PostgreSQL 失敗（job → `FAILED`，PostgreSQL 交易已回滾） |

匯入相關的錯誤回應會多一個 `importJob` 欄位，內容與 `GET /api/imports/{id}` 相同，讓呼叫端拿得到 job id 與最終狀態。

**「錯誤」和「沒有資料」是兩回事**：參數不合法回 4xx 錯誤；參數合法但沒有符合條件的資料，回 200 加空陣列（Pareto 則是 `items: []`）。

---

## ✅ `GET /api/health`

```json
{ "status": "UP", "service": "semiinsight-backend", "version": "0.2.0", "time": "2026-12-15T10:00:00Z" }
```

## ✅ `GET /api/lots`

列出所有 lot 及其 wafer，供前端的篩選選單使用。依 `testedAt` 遞增排序，wafer 依 `waferNo` 排序。

```json
[
  { "id": 1, "lotCode": "LOT-2611-01", "productCode": "SI-PMIC-A1", "testedAt": "2026-11-02T08:00:00Z",
    "wafers": [ { "id": 1, "waferNo": 1 }, { "id": 2, "waferNo": 2 }, { "id": 3, "waferNo": 3 } ] }
]
```

## ✅ `GET /api/dashboard/yield-trend?lotId=&from=&to=`

依 die 的測試日期（UTC）彙總良率。三個參數都可以省略。

| 參數 | 必填 | 說明 |
|---|---|---|
| `lotId` | 否 | 只計算這個 lot；不存在時回 404 `LOT_NOT_FOUND` |
| `from` | 否 | 起始日期，含當天 |
| `to` | 否 | 結束日期，含當天；`from == to` 合法 |

200（依 `date` 遞增）：

```json
[ { "date": "2026-11-02", "yield": 92.95, "totalDies": 468, "passedDies": 435 } ]
```

- `from` 晚於 `to` → **400 `INVALID_DATE_RANGE`，不回空陣列**。
- 範圍內沒有資料 → **200 `[]`**。

## ✅ `GET /api/dashboard/bin-pareto?lotId=&from=&to=`

只統計 failure bin（`passed = false`），依 `count` 遞減排序；數量相同時 `binCode` 小的在前。

| 參數 | 必填 | 說明 |
|---|---|---|
| `lotId` | 否 | 省略時統計所有 lot；不存在時回 404 |
| `from` / `to` | 否 | 規則同 yield-trend（含 400 `INVALID_DATE_RANGE`） |

200：

```json
{
  "lotId": 5,
  "totalFailures": 115,
  "items": [
    { "binCode": 7, "binName": "EDGE_DEFECT", "count": 74, "percent": 64.35, "cumulativePercent": 64.35 },
    { "binCode": 4, "binName": "LEAKAGE",     "count": 18, "percent": 15.65, "cumulativePercent": 80.00 }
  ]
}
```

- `percent` = 該 bin 數量 ÷ `totalFailures` × 100。
- `cumulativePercent` 用**累計的原始數量**計算後才四捨五入，所以最後一筆一定是 `100.00`。
- 沒有 failure 資料 → 200 `{ "lotId": …, "totalFailures": 0, "items": [] }`。
- 省略 `lotId` 時，回應中的 `lotId` 為 `null`。

## ✅ `GET /api/dashboard/wafer-map?waferId=`

| 參數 | 必填 | 說明 |
|---|---|---|
| `waferId` | 是 | 缺少時回 400 `MISSING_PARAMETER`；不存在時回 404 `WAFER_NOT_FOUND` |

200（`dies` 依 `y`、`x` 排序）：

```json
{
  "waferId": 13, "lotId": 5, "lotCode": "LOT-2611-05", "waferNo": 1,
  "gridX": 14, "gridY": 14,
  "totalDies": 156, "passedDies": 118, "yield": 75.64,
  "dies": [ { "x": 4, "y": 0, "binCode": 1, "binName": "PASS", "passed": true }, { "x": 7, "y": 0, "binCode": 7, "binName": "EDGE_DEFECT", "passed": false } ]
}
```

`x` 為 0…`gridX-1`（左到右），`y` 為 0…`gridY-1`（上到下）。圓形晶圓外的格點不會出現在 `dies` 裡。

---

## ✅ `POST /api/imports`

上傳一份測試結果 CSV。**同步處理**：請求結束時匯入已完成或已失敗，job 狀態都已寫入 PostgreSQL。

**請求**：`multipart/form-data`，欄位 `file`。

**CSV 欄位**（第一列為標題，順序不限）：`lot_code, product_code, wafer_no, die_x, die_y, bin_code, bin_name, tested_at`

**處理順序**

1. Spring Boot 檢查：有檔案、副檔名 `.csv`、≤ 5 MB。不通過直接回 400 / 413，**不建立 job**。
2. 建立 `import_jobs`（`PROCESSING`）並記錄 `RECEIVED` 事件。
3. 把 CSV 交給 data-service `POST /etl/clean` 清理。
4. 原始 CSV 與被拒絕的列寫入 MongoDB（失敗 → 500 `AUDIT_WRITE_FAILED`，不寫 PostgreSQL）。
5. lot code 已存在 → 409 `LOT_ALREADY_EXISTS`；每一列都被拒絕 → 400 `NO_VALID_ROWS`。
6. **單一 PostgreSQL transaction**：寫入 lot → wafers → test_results → 更新 job 最終狀態與筆數。任一步失敗整筆回滾。

**job 狀態**

| status | 意思 |
|---|---|
| `PROCESSING` | 處理中（同步模式下只在請求進行中出現；若程序在中途當掉，會停在這裡） |
| `COMPLETED` | 每一列都通過並已寫入 |
| `COMPLETED_WITH_REJECTIONS` | 部分列被拒絕；其餘已寫入，被拒絕的列與原因可查 |
| `FAILED` | 沒有寫入任何 die；`errorCode` / `errorMessage` 說明原因 |

**列層級拒絕原因**（每列只記第一個不符合的規則，依此順序檢查）

| reason | 條件 |
|---|---|
| `INVALID_WAFER_NO` | `wafer_no` 不是 1–25 的整數 |
| `INVALID_COORDINATE` | `die_x` / `die_y` 不是非負整數 |
| `COORDINATE_OUT_OF_RANGE` | 座標超出產品的 die grid，或落在圓形晶圓外（規則同 seed 產生器） |
| `MISSING_BIN` | `bin_code` 或 `bin_name` 空白 |
| `INVALID_BIN` | `bin_code` 不是正整數，或 `bin_code = 1` 與 `bin_name = PASS` 不一致 |
| `INVALID_TESTED_AT` | `tested_at` 不是 ISO-8601 時間（沒有時區時視為 UTC） |
| `DUPLICATE_DIE` | 同一 wafer、同一座標已出現過（保留第一筆，之後的拒絕） |

`passed` 由 `bin_code = 1` 決定。

**201 Created**（`Location: /api/imports/{id}`），回應同 `GET /api/imports/{id}`。

```json
{
  "id": 10, "fileName": "test_results_sample.csv", "status": "COMPLETED_WITH_REJECTIONS",
  "lotId": 9, "lotCode": "LOT-2611-09",
  "totalRows": 159, "acceptedRows": 156, "rejectedRows": 3,
  "errorCode": null, "errorMessage": null,
  "createdAt": "2026-12-18T09:00:00Z", "finishedAt": "2026-12-18T09:00:01Z",
  "rejectionSummary": [ { "reason": "COORDINATE_OUT_OF_RANGE", "count": 1 }, { "reason": "DUPLICATE_DIE", "count": 1 }, { "reason": "MISSING_BIN", "count": 1 } ],
  "rejections": [
    { "rowNumber": 158, "reason": "DUPLICATE_DIE", "message": "die (4, 0) on wafer 1 already appears on row 2",
      "raw": { "lot_code": "LOT-2611-09", "wafer_no": "1", "die_x": "4", "die_y": "0", "bin_code": "1", "...": "..." } }
  ],
  "events": [ { "stage": "RECEIVED", "message": "…", "at": "…" } ]
}
```

失敗時回對應的 4xx / 5xx 錯誤（見共通規則），body 附 `importJob`。

## ✅ `GET /api/imports/{id}`

回傳格式同上。`rejectionSummary`（依原因統計）、`rejections`（依列號排序，最多 100 筆）與 `events` 讀自 MongoDB，其餘欄位讀自 PostgreSQL。不存在 → 404 `IMPORT_JOB_NOT_FOUND`。

## 資料存放分工

| 資料 | 存放 | 原因 |
|---|---|---|
| lots / wafers / test_results | PostgreSQL | 固定結構、要 JOIN 與彙總，給 dashboard 查詢 |
| `import_jobs`（狀態、筆數、錯誤代碼） | PostgreSQL | 與匯入的資料在**同一個 transaction** 更新，狀態和資料不會不一致 |
| `raw_logs`（原始 CSV 內容） | MongoDB | 原文保存，格式隨來源改變 |
| `import_events`（處理階段事件） | MongoDB | 追蹤紀錄，形狀可變 |
| `import_rejections`（被拒絕的列、原因、原始內容） | MongoDB | 原始內容欄位不固定（可能有缺欄、多欄） |

MongoDB 的每份文件都帶 `importJobId` 與 `lotCode`（結構錯誤時可能為 `null`）。

---

## ⬜ 草案（尚未實作）

| Method & Path | 說明 |
|---|---|
| `GET /api/lots/{id}/logs` | Mongo `raw_logs`，200 `{ lotId, logs:[…] }`，404 |
| GraphQL `lotSummary(lotId)` | 唯一的 GraphQL query：`{ lotCode, product, waferCount, yield, topFailBin }` |
| 登入 / 角色 | 之後 `POST /api/imports` 會限 ENGINEER / ADMIN（403） |

---

## data-service（內部用，只有 backend 會呼叫）

### ✅ `GET /health`

### ✅ `POST /etl/clean`

只做清理與驗證，**不寫資料庫**。

請求（JSON）：

```json
{ "fileName": "test_results_sample.csv",
  "csv": "lot_code,product_code,...\nLOT-2611-09,SI-PMIC-A1,...",
  "products": { "SI-PMIC-A1": { "gridX": 14, "gridY": 14 }, "SI-MCU-B2": { "gridX": 12, "gridY": 12 } } }
```

`products` 由 backend 從 PostgreSQL 讀出後傳入，data-service 不需要連資料庫。

200：

```json
{ "lotCode": "LOT-2611-09", "productCode": "SI-PMIC-A1",
  "totalRows": 159, "acceptedCount": 156, "rejectedCount": 3,
  "accepted": [ { "waferNo": 1, "dieX": 4, "dieY": 0, "binCode": 1, "binName": "PASS", "passed": true, "testedAt": "2026-11-18T08:00:00Z" } ],
  "rejected": [ { "rowNumber": 160, "reason": "COORDINATE_OUT_OF_RANGE", "message": "…", "raw": { … } } ],
  "rejectedSummary": { "COORDINATE_OUT_OF_RANGE": 1, "DUPLICATE_DIE": 1, "MISSING_BIN": 1 } }
```

`rowNumber` 是 CSV 的實際行號（標題為第 1 行）。

**422**（結構錯誤，整份拒絕）：`{ "error": "MISSING_COLUMNS", "message": "missing required columns: bin_code" }`

---

## 變更紀錄

**v0.3（Day 3）**
1. 新增 `POST /api/imports`、`GET /api/imports/{id}` 與 data-service `POST /etl/clean`（取代草案中的 `POST /etl/test-results`）。
2. 匯入改為**同步處理**：成功回 **201**（草案原為 202 + `PENDING`）。狀態改為 `PROCESSING` / `COMPLETED` / `COMPLETED_WITH_REJECTIONS` / `FAILED`。
3. seed 中舊的 `SUCCEEDED` 狀態改名為 `COMPLETED`（意思相同：全部列都匯入）；`import_jobs` 新增 `lot_code`、`error_code` 欄位。
4. 新增匯入相關錯誤代碼；錯誤回應可附 `importJob`。
5. 登入與 403 延到 Day 4，`POST /api/imports` 目前不檢查角色。

**v0.2（Day 2）**
1. contract 從 README 移到本檔。
2. **路徑維持 `/api/dashboard/yield-trend`**（Day 2 需求寫的是 `/api/yield-trend`），讓三個 dashboard API 都在 `/api/dashboard/` 下。
3. 新增 `GET /api/lots`：前端要切換 lot / wafer，需要清單來源。
4. `bin-pareto` 的 `lotId` 從必填改為選填，並新增 `from` / `to`，讓 dashboard 的篩選列能同時作用在 yield trend 和 Pareto。
5. yield-trend 的資料點加上 `totalDies`、`passedDies`，方便 tooltip 和表格檢視顯示分母。
6. wafer-map 加上 `lotCode`、`totalDies`、`passedDies`、`yield`。
7. 明確規定日期以 UTC 解讀、`from` / `to` 都包含當天、百分比的四捨五入規則與錯誤代碼。

**v0.1（Day 1）**：初版草案。
