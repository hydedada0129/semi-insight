# SemiInsight

半導體良率分析平台（Semiconductor Yield Analytics），一週面試作品。
**目前進度：Day 1 骨架**：服務能啟動、資料庫能用模擬資料初始化、health check 可驗證。Dashboard 圖表與 API 業務邏輯還沒做。

![Day 1 skeleton](docs/day1-skeleton.png)

---

## 1. 專案目的

讓工程師上傳晶圓測試 CSV，平台負責清理與計算，再用三張圖回答三個問題：

| 問題 | 圖表 |
|---|---|
| 良率最近是升還是降？ | Yield Trend（日期 → 良率 %） |
| 主要是哪幾種失效造成的？ | Bin Pareto（failure bin 依數量排序，加上累積百分比） |
| 失效集中在晶圓哪個位置？ | Wafer Map（每顆 die 的 bin 結果） |

所有資料都是 `scripts/generate_seed.py` 用固定亂數種子產生的**模擬資料**，沒有任何真實半導體資料或個人資料。

## 2. MVP 範圍

**會做（這一週）**
- CSV 上傳 → 後端驗證權限與格式 → Python ETL 清理與計算 → 寫入 PostgreSQL / MongoDB
- 匯入任務狀態查詢
- Yield Trend、Bin Pareto、Wafer Map 三個 dashboard API 與畫面
- 依 lot 查詢原始 log
- GraphQL：只做一個 `lotSummary` 查詢
- 基本角色（ADMIN / ENGINEER / VIEWER）

**不做**
- Production 部署、Kubernetes、大數據效能調校
- 完整 JWT/RBAC、完整 RAG、多步驟 Agent
- 真實資料、真實 secret

## 3. 架構

```
┌──────────────┐  HTTP /api/*   ┌─────────────────────┐  HTTP (internal)  ┌──────────────────────┐
│  frontend    │ ─────────────▶ │  backend            │ ────────────────▶ │  data-service        │
│  Vue 3 + TS  │                │  Spring Boot (Java) │                   │  FastAPI + pandas    │
│  :5173       │ ◀───────────── │  :8080              │ ◀──────────────── │  :8000               │
└──────────────┘   JSON         │  權限 / 格式驗證     │   ETL result      │  清理、計算良率/bin   │
                                │  Dashboard API       │                   └──────────┬───────────┘
                                └───┬───────────┬─────┘                              │
                                    │           │                                    │ write
                          read/write│           │read                                ▼
                         ┌──────────▼──┐   ┌────▼─────────┐            （寫入的 DB 同左）
                         │ PostgreSQL  │   │  MongoDB     │
                         │ 結構化結果   │   │ 原始 log/事件 │
                         └─────────────┘   └──────────────┘
```

- **frontend** 只呼叫 backend（`/api/*`）。Day 1 的 `/data-api/*` proxy 只拿來顯示 data-service 的 health 狀態。
- **backend** 是唯一對外的 API：負責身分驗證、角色、CSV 格式檢查、組合 dashboard 查詢結果。
- **data-service** 不對外，只接受 backend 的呼叫，負責 pandas 清理（重複 die、缺 bin、座標超出範圍）與計算。
- **PostgreSQL**：`products`、`lots`、`wafers`、`test_results`、`import_jobs`、`users`
- **MongoDB**：`raw_logs`、`import_events`、`anomaly_events`

## 4. 資料流

1. 使用者在 Vue 選擇 CSV，送出 `POST /api/imports`（multipart）。
2. Spring Boot 檢查角色（ENGINEER/ADMIN）、副檔名、檔案大小與必要欄位 → 建立 `import_jobs`（PENDING），在 Mongo 寫入 `import_events: RECEIVED / VALIDATED`。
3. Spring Boot 把檔案交給 data-service ETL；pandas 清理後計算每顆 die 的 bin，並統計良率。
4. 結構化結果寫進 PostgreSQL（`lots`、`wafers`、`test_results`）；原始內容寫進 Mongo `raw_logs`，每個處理階段寫 `import_events`，偵測到異常就寫 `anomaly_events`。
5. `import_jobs` 更新為 SUCCEEDED / FAILED，並記錄 accepted/rejected 筆數。
6. Vue 輪詢 `GET /api/imports/{id}`，完成後改呼叫 dashboard API 畫圖。

## 5. API contract 草案

> 狀態：**草案**。Day 1 只實作了 health endpoint，其他 endpoint 都還沒寫。

共通規則
- Base path `/api`，JSON 使用 camelCase；時間用 ISO-8601 UTC，日期參數格式為 `YYYY-MM-DD`。
- `lotId`、`waferId` 是 PostgreSQL 的數字 id。
- 錯誤回應格式統一：
  ```json
  { "status": 400, "error": "INVALID_DATE_RANGE", "message": "from must not be after to", "path": "/api/dashboard/yield-trend" }
  ```

| Method & Path | 說明 | 成功 | 錯誤 |
|---|---|---|---|
| `GET /api/health` | ✅ **已實作** liveness | 200 `{status:"UP", service, version, time}` | — |
| `POST /api/imports` | multipart 欄位 `file`（CSV）。需 ENGINEER/ADMIN | **202** `{ "importJobId": 10, "status": "PENDING" }` | 400 不是 CSV 或缺必要欄位；403 角色不足；413 檔案過大 |
| `GET /api/imports/{id}` | 匯入任務狀態與事件 | 200 `{ id, fileName, status, totalRows, acceptedRows, rejectedRows, errorMessage, createdAt, finishedAt, events:[{stage, message, at}] }` | 404 |
| `GET /api/dashboard/yield-trend?lotId=&from=&to=` | 三個參數都可省略；依日期彙總良率 | 200 `[{ "date": "2026-11-02", "yield": 92.95 }]`，`yield` 是 0–100 的百分比，依 date 遞增排序 | **400 `INVALID_DATE_RANGE`：`from` 晚於 `to` 時回 400，不回空陣列**（`from == to` 合法）；400 `INVALID_DATE`：日期格式錯誤；404 找不到 lotId |
| `GET /api/dashboard/bin-pareto?lotId=` | `lotId` 必填；只計 failure bin | 200 `{ lotId, totalFailures, items:[{ binCode, binName, count, percent, cumulativePercent }] }`（依 count 遞減） | 400 缺少 lotId；404 |
| `GET /api/dashboard/wafer-map?waferId=` | `waferId` 必填 | 200 `{ waferId, lotId, waferNo, gridX, gridY, dies:[{ x, y, binCode, passed }] }` | 400 缺少 waferId；404 |
| `GET /api/lots/{id}/logs` | Mongo `raw_logs` 的資料 | 200 `{ lotId, logs:[{ waferNo, source, receivedAt, lines:[...] }] }` | 404 |
| GraphQL `lotSummary(lotId)` | 之後才做，只有這一個 query | `{ lotCode, product, waferCount, yield, topFailBin }` | — |

data-service（內部用，不對外）
- `GET /health` ✅ **已實作**
- `POST /etl/test-results`（Day 2 草案）：接收 CSV，回傳清理後的統計與被拒絕的資料列

## 6. 模擬資料（seed data）

`python3 scripts/generate_seed.py` 用固定種子產生資料，重跑結果完全相同（byte-identical）。

| 位置 | 內容 |
|---|---|
| PostgreSQL | 3 users、2 products、8 lots（2026-11-02 起每 2 天 1 個）、24 wafers（每 lot 3 片）、3,216 筆 die 級 `test_results`、9 筆 `import_jobs`（8 SUCCEEDED + 1 FAILED） |
| MongoDB | 24 筆 `raw_logs`（每片 wafer 1 筆）、34 筆 `import_events`、2 筆 `anomaly_events` |
| `data/sample/test_results_sample.csv` | **尚未匯入**的 `LOT-2611-09`（1 片 wafer），最後 3 列刻意放了髒資料：重複 die、缺 bin、座標 (99,99) 超出晶圓。留給之後的上傳與 ETL 測試 |

故意安排的資料特徵：
- Bin：`1 PASS`，失效為 `2 OPEN`、`3 SHORT`、`4 LEAKAGE`、`5 VTH_SHIFT`、`6 IDDQ_FAIL`、`7 EDGE_DEFECT`
- 晶圓邊緣的 die 失效率較高（Wafer Map 上看得出來）
- **`LOT-2611-05` 有 edge-ring 良率異常**（75.43%，同產品其他 lot 約 93%），Mongo 中對應 `YIELD_DROP` 與 `SPATIAL_PATTERN` 兩筆 anomaly
- `users.password_hash` 一律為 `DISABLED`，目前沒有可登入的帳號

## 7. 本機啟動與驗證

需求：Docker（含 compose）、Java 21 + Maven、Python 3.11+、Node 20+。

```bash
# 0) 設定（只用開發預設值）
cp .env.example .env

# 1) 資料庫（第一次啟動、volume 是空的時候才會跑 init/seed）
docker compose up -d
docker compose ps          # 兩個 container 都應顯示 (healthy)

# 驗證 seed
docker exec semiinsight-postgres psql -U semi -d semiinsight -c "SELECT count(*) FROM test_results;"   # 3216
docker exec semiinsight-mongo mongosh -u semi -p semi_dev_password --authenticationDatabase admin semiinsight \
  --quiet --eval 'db.raw_logs.countDocuments()'                                                        # 24

# 重設資料庫（會刪除 volume 並重新 seed）
docker compose down -v && docker compose up -d

# 2) backend  → http://localhost:8080/api/health
cd backend && mvn test && mvn spring-boot:run

# 3) data-service  → http://localhost:8000/health
cd data-service
python3 -m venv .venv && .venv/bin/pip install -r requirements-dev.txt
.venv/bin/python -m pytest -q
.venv/bin/uvicorn app.main:app --port 8000

# 4) frontend  → http://localhost:5173
cd frontend && npm install && npm run build && npm run dev

# 5) 透過前端 proxy 驗證
curl localhost:5173/api/health
curl localhost:5173/data-api/health
```

修改 seed 規則後：執行 `python3 scripts/generate_seed.py`，再用 `docker compose down -v && docker compose up -d` 重新初始化。

## 8. 目錄與檔案職責

```
.
├── README.md                      專案說明（本檔案）
├── .env.example                   本機開發用的預設設定（不放真實 secret）；複製成 .env 使用
├── .gitignore                     排除 .env、venv、node_modules、target、dist
├── docker-compose.yml             本機 PostgreSQL 16 + MongoDB 7，含 healthcheck 與 init script 掛載
├── scripts/
│   └── generate_seed.py           固定種子的模擬資料產生器（只用 stdlib），輸出下方三個檔案
├── db/
│   ├── postgres/init/01-schema.sql   6 張表、constraint、index
│   ├── postgres/init/02-seed.sql     【自動產生】PostgreSQL seed
│   └── mongo/init/01-seed.js         【自動產生】Mongo collection seed + index
├── data/sample/
│   └── test_results_sample.csv    【自動產生】尚未匯入、含髒資料的 CSV，供上傳/ETL 測試
├── backend/                       Spring Boot 3.5 (Java 21, Maven)
│   ├── pom.xml                    Day 1 只引入 web 與 test；JPA/Mongo/Security 之後再加
│   ├── src/main/resources/application.yml   port、版本、data-service URL
│   ├── src/main/java/com/semiinsight/SemiInsightApplication.java   進入點
│   ├── src/main/java/com/semiinsight/health/HealthController.java  GET /api/health
│   └── src/test/java/com/semiinsight/…     context load 測試、health MockMvc 測試
├── data-service/                  FastAPI + pandas
│   ├── requirements.txt           執行環境依賴（固定版本）
│   ├── requirements-dev.txt       加上 pytest、httpx
│   ├── app/main.py                FastAPI app，GET /health
│   └── tests/test_health.py       health 測試
├── frontend/                      Vue 3 + TypeScript + Vite
│   ├── package.json / tsconfig.json / index.html
│   ├── vite.config.ts             dev proxy：/api → 8080、/data-api → 8000
│   └── src/
│       ├── main.ts / style.css    掛載 app、全域樣式
│       ├── App.vue                骨架頁：服務狀態、CSV 匯入區（停用中）、三個圖表位置
│       ├── api/health.ts          health 呼叫（不會 throw，回傳 up/down 狀態）
│       └── components/            ServiceStatus.vue、PanelPlaceholder.vue
└── docs/
    └── day1-skeleton.png          Day 1 驗證時的畫面截圖
```

## 9. 目前未完成事項與風險

- 除了 health，其他 API 都還沒實作；backend 尚未連接 PostgreSQL/Mongo（health 不檢查 DB 連線）。
- 沒有 auth；`users` 只有角色資料。
- init script 只在 volume 為空時執行，改了 seed 必須 `down -v` 才會生效。
- `lots.tested_at` 是 UTC；yield trend 以 UTC 日期分組（時區規則還沒定案）。
- data-service 測試會出現 starlette 對 `httpx` TestClient 的 deprecation warning（上游套件問題，不影響結果）。
