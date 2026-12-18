# SemiInsight

半導體良率分析平台（Semiconductor Yield Analytics），一週面試作品。

![Day 3 import + dashboard](docs/day3-import.png)

## 目前進度

| 項目 | 狀態 |
|---|---|
| Day 1 骨架：Docker Compose（PostgreSQL + MongoDB）、seed 資料、三個服務的 health | ✅ 完成 |
| Day 2 讀取型資料流：Yield trend、Bin Pareto、Wafer map（PostgreSQL → Spring Boot → Vue） | ✅ 完成，已用 seed 資料驗證 |
| Day 3 寫入資料流：CSV 上傳 → Spring Boot → Python ETL → PostgreSQL / MongoDB，匯入狀態查詢 | ✅ 完成，已用 sample CSV 驗證 |
| `GET /api/lots/{id}/logs`（讀取 MongoDB raw logs） | ⬜ 未開始（目前 backend 只寫入 MongoDB，還沒有讀 log 的 API） |
| 登入 / JWT / RBAC | ⬜ 未開始；目前所有 API 都不需驗證，任何人都能上傳 |
| GraphQL `lotSummary` | ⬜ 未開始 |

---

## 1. 專案目的

讓工程師上傳晶圓測試 CSV，平台負責清理與計算，再用三張圖回答三個問題：

| 問題 | 圖表 |
|---|---|
| 良率最近是升還是降？ | Yield Trend（日期 → 良率 %） |
| 主要是哪幾種失效造成的？ | Bin Pareto（failure bin 依數量排序，加上累積百分比） |
| 失效集中在晶圓哪個位置？ | Wafer Map（每顆 die 的 pass / fail） |

所有資料都是 `scripts/generate_seed.py` 用固定亂數種子產生的**模擬資料**，沒有任何真實半導體資料或個人資料。

## 2. MVP 範圍

**會做（這一週）**
- ✅ CSV 上傳 → 後端驗證格式 → Python ETL 清理 → 寫入 PostgreSQL / MongoDB（Day 3）
- ✅ 匯入任務狀態查詢（Day 3）
- ✅ Yield Trend、Bin Pareto、Wafer Map 三個 dashboard API 與畫面（Day 2）
- ⬜ 依 lot 查詢原始 log
- ⬜ GraphQL：只做一個 `lotSummary` 查詢
- ⬜ 基本角色（ADMIN / ENGINEER / VIEWER）

**不做**
- Production 部署、Kubernetes、大數據效能調校
- 完整 JWT/RBAC、完整 RAG、多步驟 Agent
- 真實資料、真實 secret

## 3. 架構

```
┌──────────────┐  HTTP /api/*   ┌─────────────────────┐  POST /etl/clean   ┌──────────────────────┐
│  frontend    │ ─────────────▶ │  backend            │ ─────────────────▶ │  data-service        │
│  Vue 3 + TS  │                │  Spring Boot (Java) │   CSV + 產品資訊    │  FastAPI + pandas    │
│  :5173       │ ◀───────────── │  :8080              │ ◀───────────────── │  :8000               │
└──────────────┘   JSON         └───┬───────────┬─────┘  accepted/rejected  │  只清理，不連資料庫   │
                                    │ JDBC      │ MongoDB driver            └──────────────────────┘
                         ┌──────────▼──┐   ┌────▼─────────┐
                         │ PostgreSQL  │   │  MongoDB     │
                         │ 結構化結果   │   │ 原始 log /    │
                         │ + job 狀態   │   │ 事件 / 拒絕列 │
                         └─────────────┘   └──────────────┘
```

- **frontend** 只呼叫 backend 的 `/api/*`（開發時透過 Vite proxy），不直接連資料庫，也不呼叫 data-service。
- **backend** 是唯一對外的 API，也是唯一寫資料庫的服務。各功能都分成 Controller（收參數、驗證）→ Service（邏輯）→ Repository / Store（資料存取）。
- **data-service** 只有 backend 會呼叫。它只做清理與驗證，回傳 accepted / rejected 列，**不寫任何資料庫**；需要的產品 die grid 由 backend 一起傳過去。

## 4. 資料流

**讀取（✅ Day 2）**

```
Vue 篩選列 → GET /api/dashboard/* → DashboardController（驗證）
  → DashboardService（唯一計算良率 / Pareto 的地方）→ DashboardRepository（SQL）→ JSON → 圖表
```

**寫入（✅ Day 3，同步處理：上傳請求結束時匯入已完成或已失敗）**

```
Vue 選檔上傳 → POST /api/imports (multipart)
  ImportController   檢查：有檔案、.csv、≤ 5 MB            ── 不通過 → 400 / 413（不建立 job）
  ImportService
   1. import_jobs 建立 PROCESSING（獨立 commit，之後任何失敗都查得到）   Mongo: RECEIVED
   2. data-service POST /etl/clean
        結構錯誤（缺欄位、空檔、多個 lot…）→ job FAILED，400
        無回應 → job FAILED，502
   3. Mongo: 原始 CSV（raw_logs）、ETL_COMPLETED 事件、被拒絕的列（import_rejections）
        Mongo 寫入失敗 → job FAILED，500，不寫 PostgreSQL
   4. lot code 已存在 → job FAILED，409；每列都被拒絕 → job FAILED，400
   5. PostgreSQL 單一 transaction：lots → wafers → test_results → job 最終狀態
        任一步失敗 → 整筆回滾，job FAILED，500
   6. Mongo: IMPORT_COMPLETED 事件
  → 201 + job（狀態、accepted / rejected 筆數、拒絕原因）
Vue 重新載入 lot 清單 → 篩選自動切到新 lot → 三張圖顯示匯入的資料
```

## 5. API

完整 contract（參數、回應格式、錯誤代碼、拒絕原因、變更紀錄）在 **[docs/api-contract.md](docs/api-contract.md)**。

| Endpoint | 狀態 |
|---|---|
| `GET /api/health` | ✅ |
| `GET /api/lots` | ✅ |
| `GET /api/dashboard/yield-trend?lotId=&from=&to=` | ✅ |
| `GET /api/dashboard/bin-pareto?lotId=&from=&to=` | ✅ |
| `GET /api/dashboard/wafer-map?waferId=` | ✅ |
| `POST /api/imports`（multipart `file`） | ✅ Day 3 |
| `GET /api/imports/{id}` | ✅ Day 3 |
| data-service `POST /etl/clean`（內部） | ✅ Day 3 |
| `GET /api/lots/{id}/logs`、GraphQL、登入 | ⬜ 草案 |

**匯入狀態**：`PROCESSING` → `COMPLETED`（全部列都匯入）/ `COMPLETED_WITH_REJECTIONS`（部分列被拒絕，其餘已匯入）/ `FAILED`（沒有寫入任何 die）。

**實際呼叫範例（sample CSV）**

```bash
$ curl -F "file=@data/sample/test_results_sample.csv" localhost:8080/api/imports
HTTP 201
{"id":10,"fileName":"test_results_sample.csv","status":"COMPLETED_WITH_REJECTIONS","lotId":9,"lotCode":"LOT-2611-09",
 "totalRows":159,"acceptedRows":156,"rejectedRows":3,"errorCode":null,"errorMessage":null, …,
 "rejectionSummary":[{"reason":"COORDINATE_OUT_OF_RANGE","count":1},{"reason":"DUPLICATE_DIE","count":1},{"reason":"MISSING_BIN","count":1}],
 "rejections":[
   {"rowNumber":158,"reason":"DUPLICATE_DIE","message":"die (4, 0) on wafer 1 already appears on row 2","raw":{…}},
   {"rowNumber":159,"reason":"MISSING_BIN","message":"bin_code and bin_name are required","raw":{…}},
   {"rowNumber":160,"reason":"COORDINATE_OUT_OF_RANGE","message":"die (99, 99) is outside the 14x14 die grid","raw":{…}}],
 "events":[{"stage":"RECEIVED",…},{"stage":"ETL_COMPLETED",…},{"stage":"IMPORT_COMPLETED",…}]}

$ curl -F "file=@data/sample/test_results_sample.csv" localhost:8080/api/imports      # 同一份再傳一次
HTTP 409
{"status":409,"error":"LOT_ALREADY_EXISTS","message":"Lot LOT-2611-09 has already been imported; no rows were written",
 "path":"/api/imports","importJob":{"id":11,"status":"FAILED","acceptedRows":0, …}}

$ curl -F "file=@missing_bin_code.csv" localhost:8080/api/imports                    # 缺 bin_code 欄位
HTTP 400
{"status":400,"error":"MISSING_COLUMNS","message":"missing required columns: bin_code",
 "path":"/api/imports","importJob":{"id":12,"status":"FAILED", …}}
```

Day 2 dashboard API 的範例見 contract；「錯誤」和「沒有資料」仍然分開處理：`from` 晚於 `to` 回 400，範圍內沒資料回 200 `[]`。

## 6. 模擬資料（seed data）

`python3 scripts/generate_seed.py` 用固定種子產生資料，重跑結果完全相同（byte-identical）。

| 位置 | 內容 |
|---|---|
| PostgreSQL | 3 users、2 products、8 lots（2026-11-02 起每 2 天 1 個）、24 wafers、3,216 筆 die 級 `test_results`、9 筆 `import_jobs`（8 `COMPLETED` + 1 `FAILED`） |
| MongoDB | 24 筆 `raw_logs`、34 筆 `import_events`、2 筆 `anomaly_events`；`import_rejections` 為空，由匯入時寫入 |
| `data/sample/test_results_sample.csv` | **尚未匯入**的 `LOT-2611-09`（159 列），最後 3 列刻意放了髒資料：重複 die（第 158 行）、缺 bin（159）、座標 (99,99) 超出範圍（160）。可以直接拿來上傳測試 |

Day 3 只改了 `import_jobs` 的欄位：舊狀態 `SUCCEEDED` 改名為 `COMPLETED`（意思相同），並新增 `lot_code`、`error_code` 兩欄。lots / wafers / test_results / sample CSV 都沒有變動。

故意安排的資料特徵：
- Bin：`1 PASS`，失效為 `2 OPEN`、`3 SHORT`、`4 LEAKAGE`、`5 VTH_SHIFT`、`6 IDDQ_FAIL`、`7 EDGE_DEFECT`
- **`LOT-2611-05` 有 edge-ring 良率異常**（75.43%，同產品其他 lot 約 93%）
- `users.password_hash` 一律為 `DISABLED`，目前沒有可登入的帳號

## 7. 本機啟動與驗證

需求：Docker（含 compose）、Java 21 + Maven、Python 3.11+、Node 20+。

```bash
# 0) 設定（只用開發預設值）
cp .env.example .env

# 1) 資料庫（volume 是空的時候才會跑 init/seed）
docker compose up -d
docker compose down -v && docker compose up -d   # 重設並重新 seed（schema 有改時必須執行）

# 2) data-service → http://localhost:8000（匯入需要它）
cd data-service
python3 -m venv .venv && .venv/bin/pip install -r requirements-dev.txt
.venv/bin/python -m pytest -q                       # 38 個清理規則與 endpoint 測試
.venv/bin/uvicorn app.main:app --port 8000

# 3) backend → http://localhost:8080
cd backend
mvn test                                   # 單元 + web 層測試（不需資料庫，整合測試自動略過）
SEMIINSIGHT_DB_TESTS=true mvn test         # 加上整合測試（需要「剛 seed 完」的資料庫）
mvn spring-boot:run

# 4) 端對端檢查（需要剛 seed 完的資料庫 + data-service + backend）
scripts/smoke-api.sh                       # Day 2：14 個 dashboard 請求
scripts/smoke-import.sh                    # Day 3：上傳 sample、重複上傳、缺欄位，並查 PostgreSQL / MongoDB 筆數

# 5) frontend → http://localhost:5173
cd frontend && npm install
npm run build                              # vue-tsc 型別檢查 + production build
npm run dev
```

`smoke-import.sh` 會真的匯入 `LOT-2611-09`；之後要再跑整合測試或 smoke 腳本，先 `docker compose down -v && docker compose up -d`。

## 8. 目錄與檔案職責

```
.
├── README.md                      專案說明（本檔案）
├── .env.example                   本機開發用的預設設定（不放真實 secret）
├── docker-compose.yml             本機 PostgreSQL 16 + MongoDB 7
├── scripts/
│   ├── generate_seed.py           固定種子的模擬資料產生器，輸出 db/ 與 data/sample/ 的檔案
│   ├── smoke-api.sh               Day 2 dashboard API 的 14 個請求檢查
│   └── smoke-import.sh            Day 3 匯入流程的端對端檢查（含資料庫筆數）
├── db/
│   ├── postgres/init/01-schema.sql   6 張表、constraint、index（import_jobs 狀態與欄位於 Day 3 調整）
│   ├── postgres/init/02-seed.sql     【自動產生】PostgreSQL seed
│   └── mongo/init/01-seed.js         【自動產生】Mongo seed 與 index（含 import_rejections）
├── data/sample/test_results_sample.csv   【自動產生】尚未匯入、含 3 列髒資料的 CSV
├── docs/
│   ├── api-contract.md            API contract（唯一來源，含變更紀錄）
│   └── day1-skeleton.png、day2-dashboard.png、day3-import.png   各階段截圖
├── data-service/                  FastAPI + pandas
│   ├── app/main.py                GET /health、POST /etl/clean（JSON 進出，結構錯誤回 422）
│   ├── app/etl.py                 清理規則：結構錯誤整份拒絕、列錯誤逐列拒絕；純函式，不碰資料庫
│   ├── tests/test_etl.py          清理規則測試（結構錯誤、每種列錯誤、重複 die、sample CSV）
│   └── tests/test_clean_endpoint.py、test_health.py
├── backend/                       Spring Boot 3.5 (Java 21, Maven)
│   ├── pom.xml                    web、jdbc、PostgreSQL driver、MongoDB、test
│   ├── src/main/resources/application.yml   datasource、MongoDB、上傳上限 5 MB、data-service URL 與 timeout
│   └── src/main/java/com/semiinsight/
│       ├── health/                GET /api/health
│       ├── common/error/          ApiException、統一錯誤格式 ErrorResponse（匯入失敗時附 importJob）、GlobalExceptionHandler
│       ├── lot/                   GET /api/lots（Controller / Service / Repository）
│       ├── dashboard/             三個 dashboard API；DashboardService 是唯一計算良率與 Pareto 的地方
│       └── imports/
│           ├── ImportController.java     POST /api/imports、GET /api/imports/{id}；檢查檔案是否存在、副檔名、大小
│           ├── ImportService.java        匯入流程協調：建立 job → 呼叫 ETL → 寫 Mongo → PostgreSQL transaction；每個失敗都標 FAILED
│           ├── DataServiceClient.java    呼叫 data-service；422 → 結構錯誤，連不上 → DATA_SERVICE_UNAVAILABLE
│           ├── ImportJobRepository.java  import_jobs 的建立、完成、失敗與查詢
│           ├── ImportDataRepository.java 產品目錄、lot 是否存在、寫入 lots / wafers / test_results（批次）
│           ├── ImportAuditStore.java     MongoDB：raw_logs、import_events、import_rejections 的寫入與查詢
│           ├── ImportJobView.java        API 回應（job + 拒絕摘要 + 拒絕列 + 事件）
│           ├── EtlResult.java            data-service 回應的型別
│           ├── ImportStatus.java         PROCESSING / COMPLETED / COMPLETED_WITH_REJECTIONS / FAILED
│           └── ImportFailedException.java 匯入失敗的例外，帶著 job 讓錯誤回應也有 job id 與狀態
│   └── src/test/java/com/semiinsight/
│       ├── dashboard/             Day 2 測試（service、controller、seed 整合）
│       └── imports/
│           ├── ImportServiceTest.java       流程與每種失敗（mock 依賴）：結構錯誤、502、409、unique 衝突、全部拒絕、DB 失敗、Mongo 失敗、非 UTF-8
│           ├── ImportControllerTest.java    上傳前檢查與 HTTP 對應
│           └── ImportIntegrationTest.java   真的 PostgreSQL + MongoDB：部分匯入、結構錯誤不留 lot、409 die 數不變、交易中途失敗整筆回滾
└── frontend/                      Vue 3 + TypeScript + Vite
    ├── vite.config.ts             dev proxy：/api → 8080（只有這一條）
    └── src/
        ├── App.vue                Dashboard 頁：匯入區 + 篩選列 + 三張圖卡；匯入成功後切到新 lot
        ├── api/http.ts            fetch 包裝（GET / multipart POST）；非 2xx 轉成 ApiError，保留後端錯誤 body
        ├── api/imports.ts         匯入 API 型別與 uploadCsv()
        ├── api/dashboard.ts、api/health.ts
        ├── composables/           useRemote（圖表四種狀態）、useElementWidth
        └── components/
            ├── ImportPanel.vue    選檔、上傳中、成功、完成但有拒絕、失敗；顯示筆數與拒絕原因
            ├── FilterBar.vue、ChartCard.vue、ChartTooltip.vue、ServiceStatus.vue
            └── charts/            YieldTrendChart、BinParetoChart、WaferMapChart（SVG）
```

## 9. 設計決策（Day 3）

- **CSV 為什麼一定先經過 Spring Boot？** 它是唯一對外入口：檔案檢查、建立 job、之後的權限控管都集中在這裡；Python 和資料庫不對外開放，也就不需要各自處理驗證與帳密。Python 只負責「判斷資料對不對」，寫入由 Spring Boot 協調，交易邊界才會在同一個地方。
- **為什麼結構錯誤整份拒絕、列錯誤部分匯入？** 結構錯誤（缺欄位、混了兩個 lot）代表整份檔案的解讀不可信，匯入任何一列都可能是錯的。列錯誤只影響那一列，其餘資料仍然可信，丟掉整份反而損失好資料；但狀態會標 `COMPLETED_WITH_REJECTIONS`，被拒絕的列與原因都查得到，不會假裝資料完整。
- **為什麼這樣分 PostgreSQL / MongoDB？** die 結果要 JOIN、彙總，放 PostgreSQL。job 狀態也放 PostgreSQL，因為它要和匯入資料在**同一個 transaction** 更新，狀態才不會和資料不一致。原始 CSV、事件和被拒絕列的原始內容形狀不固定，放 MongoDB。
- **重複上傳怎麼防？** 先查 lot code 是否已存在，存在就回 409、job 標 `FAILED`，不寫任何 die。兩個請求同時上傳同一個 lot 時，真正擋住的是 `lots.lot_code` 的 UNIQUE constraint：第二筆的 transaction 失敗回滾，同樣回 409。
- **中途失敗怎麼辦？** job 在一開始就獨立 commit 成 `PROCESSING`，之後每個失敗點都把它改成 `FAILED` 並寫入原因。PostgreSQL 的資料寫入在單一 transaction 裡，失敗就整筆回滾，不會留下只有 lot 沒有 die 的半套資料（有整合測試故意讓 transaction 中途失敗來驗證）。MongoDB 的必要紀錄在 transaction 之前寫，寫不進去就不碰 PostgreSQL。

## 10. 未完成事項與已知限制

- **同步處理**：大檔案會讓上傳請求變久（上限 5 MB）。狀態已經持久化，之後可改成非同步：POST 回 202，前端輪詢 `GET /api/imports/{id}`。
- **job 可能停在 `PROCESSING`**：如果 backend 程序在匯入中途當掉，或 PostgreSQL 本身斷線導致連「標記 FAILED」都寫不進去，job 會停在 `PROCESSING`。目前沒有排程去清理這種過期 job。
- **MongoDB 和 PostgreSQL 不在同一個 transaction**：失敗的匯入在 MongoDB 仍會留下 raw log、事件與拒絕列（都帶 job id，可對應到 `FAILED` 的 job），這是刻意保留的稽核紀錄。匯入成功後的最後一個事件（`IMPORT_COMPLETED`）寫入失敗只會記 log，不影響結果，因為 PostgreSQL 的 job 狀態才是準的。
- **`GET /api/imports/{id}` 讀 MongoDB**：MongoDB 掛掉時，job 本身照樣回傳，但拒絕原因與事件會是空的。拒絕列一次最多回 100 筆。
- **RECEIVED 事件沒有 lot code**：收到檔案時還沒解析，所以第一個事件的 `lotCode` 是 `null`；之後的事件都有。
- **沒有 auth**：任何人都能上傳，`submitted_by` 目前是空的。
- **schema 沒有 migration 工具**：Day 3 改了 `import_jobs`，既有的資料庫 volume 必須 `docker compose down -v` 重建。
- **前端沒有自動化測試**：畫面用 Playwright 腳本手動驗證（上傳 sample、重複上傳、缺欄位、乾淨檔案、三張圖切到新 lot），腳本沒有放進 repo。
- **日期以 UTC 解讀**；`tested_at` 沒有時區時也視為 UTC。
- data-service 測試有上游套件的 deprecation warning（starlette 對 httpx），不影響結果。
