# SemiInsight API contract

> 版本：v0.2（Day 2）。本檔是 API contract 的唯一來源，README 只放摘要並連到這裡。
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

## ⬜ 草案（尚未實作）

| Method & Path | 說明 | 成功 | 錯誤 |
|---|---|---|---|
| `POST /api/imports` | multipart 欄位 `file`（CSV），需 ENGINEER/ADMIN | **202** `{ importJobId, status: "PENDING" }` | 400 不是 CSV 或缺必要欄位；403 角色不足；413 檔案過大 |
| `GET /api/imports/{id}` | 匯入任務狀態與事件 | 200 `{ id, fileName, status, totalRows, acceptedRows, rejectedRows, errorMessage, createdAt, finishedAt, events:[{stage, message, at}] }` | 404 |
| `GET /api/lots/{id}/logs` | Mongo `raw_logs` | 200 `{ lotId, logs:[{ waferNo, source, receivedAt, lines:[...] }] }` | 404 |
| GraphQL `lotSummary(lotId)` | 唯一的 GraphQL query | `{ lotCode, product, waferCount, yield, topFailBin }` | — |

data-service（內部用，只有 backend 會呼叫）：
- ✅ `GET /health`
- ⬜ `POST /etl/test-results`：接收 CSV，回傳清理後的統計與被拒絕的資料列

---

## 變更紀錄

**v0.2（Day 2）**
1. contract 從 README 移到本檔。
2. **路徑維持 `/api/dashboard/yield-trend`**（Day 2 需求寫的是 `/api/yield-trend`），讓三個 dashboard API 都在 `/api/dashboard/` 下。
3. 新增 `GET /api/lots`：前端要切換 lot / wafer，需要清單來源。
4. `bin-pareto` 的 `lotId` 從必填改為選填，並新增 `from` / `to`，讓 dashboard 的篩選列能同時作用在 yield trend 和 Pareto。
5. yield-trend 的資料點加上 `totalDies`、`passedDies`，方便 tooltip 和表格檢視顯示分母。
6. wafer-map 加上 `lotCode`、`totalDies`、`passedDies`、`yield`。
7. 明確規定日期以 UTC 解讀、`from` / `to` 都包含當天、百分比的四捨五入規則與錯誤代碼。

**v0.1（Day 1）**：初版草案。
