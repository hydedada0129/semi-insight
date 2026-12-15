# SemiInsight

半導體良率分析平台（Semiconductor Yield Analytics），一週面試作品。

![Day 2 dashboard](docs/day2-dashboard.png)

## 目前進度

| 項目 | 狀態 |
|---|---|
| Day 1 骨架：Docker Compose（PostgreSQL + MongoDB）、seed 資料、三個服務的 health | ✅ 完成 |
| Day 2 讀取型資料流：Yield trend、Bin Pareto、Wafer map（PostgreSQL → Spring Boot → Vue） | ✅ 完成，已用 seed 資料驗證 |
| CSV 上傳、Python ETL、匯入狀態查詢 | ⬜ 未開始 |
| `GET /api/lots/{id}/logs`（MongoDB raw logs） | ⬜ 未開始；backend 尚未連接 MongoDB |
| 登入 / JWT / RBAC | ⬜ 未開始；目前所有 API 都不需驗證 |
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
- CSV 上傳 → 後端驗證權限與格式 → Python ETL 清理與計算 → 寫入 PostgreSQL / MongoDB
- 匯入任務狀態查詢
- Yield Trend、Bin Pareto、Wafer Map 三個 dashboard API 與畫面（✅ Day 2）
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
│  Vue 3 + TS  │                │  Spring Boot (Java) │   （尚未串接）      │  FastAPI + pandas    │
│  :5173       │ ◀───────────── │  :8080              │ ◀──────────────── │  :8000               │
└──────────────┘   JSON         └───┬───────────┬─────┘                   └──────────────────────┘
                                    │ JDBC      │（尚未串接）
                         ┌──────────▼──┐   ┌────▼─────────┐
                         │ PostgreSQL  │   │  MongoDB     │
                         │ 結構化結果   │   │ 原始 log/事件 │
                         └─────────────┘   └──────────────┘
```

- **frontend** 只呼叫 backend 的 `/api/*`（開發時透過 Vite proxy），不直接連資料庫，也不呼叫 data-service。
- **backend** 是唯一對外的 API。Dashboard 採三層架構：

  | 層 | 類別 | 職責 |
  |---|---|---|
  | Controller | `DashboardController` | 接收參數、驗證型別與日期範圍（`from > to` → 400），然後交給 Service。不做任何計算 |
  | Service | `DashboardService` | **良率與 Pareto 百分比只在這裡計算**（`percent()` / `yieldPercent()`），也負責 Pareto 排序和「lot 是否存在」的檢查 |
  | Repository | `DashboardRepository` | PostgreSQL 查詢（`JdbcClient` + SQL），只回傳原始計數與資料列，不算百分比 |

- **data-service** 不對外，之後會由 backend 呼叫來做 pandas 清理。目前只有 health。
- **PostgreSQL**：`products`、`lots`、`wafers`、`test_results`、`import_jobs`、`users`
- **MongoDB**：`raw_logs`、`import_events`、`anomaly_events`（目前只有 seed，還沒有 API 讀取）

## 4. 資料流

**讀取（✅ Day 2 已完成）**

```
Vue 篩選列（from / to / lot / wafer）
  → GET /api/dashboard/*（Vite proxy → :8080）
  → DashboardController：驗證參數
  → DashboardService：檢查 lot 存在 → 呼叫 repository → 計算良率 / 排序 / 累計百分比
  → DashboardRepository：SQL 查 test_results（JOIN wafers / lots / products）
  → JSON → Vue 依狀態顯示 loading / error / empty / 圖表
```

**寫入（⬜ 尚未實作，規劃）**

1. 使用者在 Vue 選擇 CSV，送出 `POST /api/imports`。
2. Spring Boot 檢查角色、副檔名、大小與必要欄位 → 建立 `import_jobs`（PENDING），在 Mongo 寫入 `import_events`。
3. Spring Boot 把檔案交給 data-service；pandas 清理後計算每顆 die 的 bin。
4. 結構化結果寫進 PostgreSQL，原始內容寫進 Mongo `raw_logs`，異常寫 `anomaly_events`。
5. Vue 輪詢 `GET /api/imports/{id}`，完成後重新載入 dashboard。

## 5. API

完整 contract（參數、回應格式、錯誤代碼、變更紀錄）在 **[docs/api-contract.md](docs/api-contract.md)**。

| Endpoint | 狀態 |
|---|---|
| `GET /api/health` | ✅ |
| `GET /api/lots` | ✅（Day 2 新增，供篩選選單使用） |
| `GET /api/dashboard/yield-trend?lotId=&from=&to=` | ✅ |
| `GET /api/dashboard/bin-pareto?lotId=&from=&to=` | ✅ |
| `GET /api/dashboard/wafer-map?waferId=` | ✅ |
| `POST /api/imports`、`GET /api/imports/{id}`、`GET /api/lots/{id}/logs`、GraphQL | ⬜ 草案 |

**「錯誤」和「沒有資料」是分開的：**

```bash
$ curl -i 'localhost:8080/api/dashboard/yield-trend?from=2026-11-10&to=2026-11-01'
HTTP/1.1 400
{"status":400,"error":"INVALID_DATE_RANGE","message":"from (2026-11-10) must not be after to (2026-11-01)","path":"/api/dashboard/yield-trend"}

$ curl -i 'localhost:8080/api/dashboard/yield-trend?from=2027-01-01&to=2027-01-31'
HTTP/1.1 200
[]
```

其他實際回應範例（seed 資料）：

```bash
$ curl 'localhost:8080/api/dashboard/yield-trend?lotId=5'
[{"date":"2026-11-10","yield":75.43,"totalDies":468,"passedDies":353}]

$ curl 'localhost:8080/api/dashboard/bin-pareto?lotId=5'
{"lotId":5,"totalFailures":115,"items":[
  {"binCode":7,"binName":"EDGE_DEFECT","count":74,"percent":64.35,"cumulativePercent":64.35},
  {"binCode":4,"binName":"LEAKAGE","count":18,"percent":15.65,"cumulativePercent":80.00},
  {"binCode":2,"binName":"OPEN","count":11,"percent":9.57,"cumulativePercent":89.57},
  {"binCode":6,"binName":"IDDQ_FAIL","count":7,"percent":6.09,"cumulativePercent":95.65},
  {"binCode":5,"binName":"VTH_SHIFT","count":3,"percent":2.61,"cumulativePercent":98.26},
  {"binCode":3,"binName":"SHORT","count":2,"percent":1.74,"cumulativePercent":100.00}]}

$ curl 'localhost:8080/api/dashboard/wafer-map?waferId=13'
{"waferId":13,"lotId":5,"lotCode":"LOT-2611-05","waferNo":1,"gridX":14,"gridY":14,
 "totalDies":156,"passedDies":118,"yield":75.64,
 "dies":[{"x":4,"y":0,"binCode":1,"binName":"PASS","passed":true}, … 156 筆]}
```

## 6. 模擬資料（seed data）

`python3 scripts/generate_seed.py` 用固定種子產生資料，重跑結果完全相同（byte-identical）。Day 2 沒有修改任何 seed。

| 位置 | 內容 |
|---|---|
| PostgreSQL | 3 users、2 products、8 lots（2026-11-02 起每 2 天 1 個）、24 wafers（每 lot 3 片）、3,216 筆 die 級 `test_results`、9 筆 `import_jobs` |
| MongoDB | 24 筆 `raw_logs`、34 筆 `import_events`、2 筆 `anomaly_events` |
| `data/sample/test_results_sample.csv` | **尚未匯入**的 `LOT-2611-09`，最後 3 列刻意放了髒資料，留給之後的 ETL 測試 |

故意安排的資料特徵：
- Bin：`1 PASS`，失效為 `2 OPEN`、`3 SHORT`、`4 LEAKAGE`、`5 VTH_SHIFT`、`6 IDDQ_FAIL`、`7 EDGE_DEFECT`
- 晶圓邊緣的 die 失效率較高
- **`LOT-2611-05` 有 edge-ring 良率異常**（75.43%，同產品其他 lot 約 93%）：yield trend 在 Nov 10 明顯下凹，Pareto 由 `EDGE_DEFECT` 佔 64%，wafer map（wafer id 13–15）的 fail 集中在外圈
- `users.password_hash` 一律為 `DISABLED`，目前沒有可登入的帳號

## 7. 本機啟動與驗證

需求：Docker（含 compose）、Java 21 + Maven、Python 3.11+、Node 20+。

```bash
# 0) 設定（只用開發預設值）
cp .env.example .env

# 1) 資料庫（第一次啟動、volume 是空的時候才會跑 init/seed）
docker compose up -d
docker compose ps                    # 兩個 container 都應顯示 (healthy)
docker compose down -v && docker compose up -d   # 重設並重新 seed

# 2) backend → http://localhost:8080
cd backend
mvn test                                   # 單元 + web 層測試（不需資料庫；整合測試會被略過）
SEMIINSIGHT_DB_TESTS=true mvn test         # 再加上對 seed 資料庫的整合測試（需先 docker compose up）
mvn spring-boot:run

# 3) API smoke check（需 backend 已啟動）
scripts/smoke-api.sh                       # 14 個請求，檢查 HTTP 狀態並印出回應

# 4) frontend → http://localhost:5173
cd frontend && npm install
npm run build                              # vue-tsc 型別檢查 + production build
npm run dev

# 5) data-service（Day 2 沒有用到，只有 health）→ http://localhost:8000/health
cd data-service
python3 -m venv .venv && .venv/bin/pip install -r requirements-dev.txt
.venv/bin/python -m pytest -q
.venv/bin/uvicorn app.main:app --port 8000
```

連線設定都有和 `.env.example` 相同的預設值（見 `backend/src/main/resources/application.yml`），可用環境變數覆寫。

## 8. 目錄與檔案職責

```
.
├── README.md                      專案說明（本檔案）
├── .env.example                   本機開發用的預設設定（不放真實 secret）
├── docker-compose.yml             本機 PostgreSQL 16 + MongoDB 7
├── scripts/
│   ├── generate_seed.py           固定種子的模擬資料產生器，輸出 db/ 與 data/sample/ 的檔案
│   └── smoke-api.sh               對執行中的 backend 打 14 個請求，驗證狀態碼
├── db/
│   ├── postgres/init/01-schema.sql   6 張表、constraint、index
│   ├── postgres/init/02-seed.sql     【自動產生】PostgreSQL seed
│   └── mongo/init/01-seed.js         【自動產生】Mongo seed
├── data/sample/test_results_sample.csv   【自動產生】尚未匯入、含髒資料的 CSV
├── docs/
│   ├── api-contract.md            API contract（唯一來源，含變更紀錄）
│   ├── day1-skeleton.png          Day 1 畫面截圖
│   └── day2-dashboard.png         Day 2 dashboard 截圖
├── backend/                       Spring Boot 3.5 (Java 21, Maven)
│   ├── pom.xml                    web、jdbc、PostgreSQL driver、test
│   ├── src/main/resources/application.yml   port、datasource（唯讀連線池）、版本
│   └── src/main/java/com/semiinsight/
│       ├── SemiInsightApplication.java      進入點
│       ├── health/HealthController.java     GET /api/health
│       ├── common/error/
│       │   ├── ApiException.java            帶 HTTP 狀態與錯誤代碼的例外
│       │   ├── ErrorResponse.java           統一錯誤格式 {status, error, message, path}
│       │   └── GlobalExceptionHandler.java  把各種例外轉成 ErrorResponse（400/404/500）
│       ├── lot/
│       │   ├── LotController.java           GET /api/lots
│       │   ├── LotService.java              轉呼叫 repository
│       │   ├── LotRepository.java           lots + wafers 查詢，組成巢狀清單
│       │   └── LotSummary.java              回應 DTO
│       └── dashboard/
│           ├── DashboardController.java     三個 dashboard endpoint：接收與驗證參數
│           ├── DateRange.java               含首尾的 UTC 日期範圍；建構時拒絕 from > to
│           ├── DashboardService.java        良率、Pareto 排序與累計百分比（唯一計算處）
│           ├── DashboardRepository.java     SQL 查詢，只回傳計數與資料列
│           ├── DashboardRows.java           repository 回傳的資料列型別
│           └── DashboardDtos.java           API 回應 DTO
│   └── src/test/java/com/semiinsight/
│       ├── SemiInsightApplicationTests.java   整個 app 能啟動
│       ├── health/HealthControllerTest.java
│       └── dashboard/
│           ├── DashboardServiceTest.java          計算邏輯（mock repository）
│           ├── DashboardControllerTest.java       參數驗證與錯誤對應（mock service）
│           └── DashboardSeedIntegrationTest.java  打真的 seed 資料庫（SEMIINSIGHT_DB_TESTS=true 才跑）
├── data-service/                  FastAPI + pandas（目前只有 GET /health）
│   ├── app/main.py、tests/test_health.py、requirements*.txt
└── frontend/                      Vue 3 + TypeScript + Vite
    ├── vite.config.ts             dev proxy：/api → 8080（只有這一條）
    └── src/
        ├── App.vue                Dashboard 頁：篩選列 + 三張圖卡，管理篩選狀態與資料載入
        ├── style.css              設計 token（淺色 / 深色）
        ├── format.ts              顯示用格式化（不做計算）
        ├── api/
        │   ├── http.ts            fetch 包裝；非 2xx 轉成 ApiError（保留後端錯誤代碼）
        │   ├── dashboard.ts       API 型別與呼叫函式
        │   └── health.ts          health 檢查
        ├── composables/
        │   ├── useRemote.ts       一次 API 呼叫的 loading / error / empty / ready 狀態；忽略過時回應
        │   └── useElementWidth.ts 量測容器寬度給 SVG 圖表用
        └── components/
            ├── FilterBar.vue      from / to / lot / wafer 篩選列
            ├── ChartCard.vue      圖卡外框：依狀態顯示 loading / error / empty / 圖表，附表格檢視
            ├── ChartTooltip.vue   圖表 tooltip
            ├── ServiceStatus.vue  backend health 指示燈
            └── charts/
                ├── YieldTrendChart.vue   折線圖（SVG），crosshair tooltip、鍵盤左右鍵、標出最低點與最新點
                ├── BinParetoChart.vue    長條 + 累計百分比線，共用 0–100% 單一 y 軸，含 80% 參考線
                └── WaferMapChart.vue     die 格點圖，pass / fail，hover 顯示座標與 bin
```

## 9. 未完成事項與已知限制

- **寫入資料流尚未實作**：CSV 上傳、Python ETL、匯入狀態查詢、`/api/lots/{id}/logs`、GraphQL 都還沒做。backend 還沒連 MongoDB。
- **沒有 auth**：所有 API 都不需登入，`users` 只有角色資料。
- **frontend 沒有自動化測試**：Day 2 的畫面是用 Playwright 腳本手動驗證的（載入、切換 lot / wafer、錯誤、空資料、深色模式），腳本沒有放進 repo。
- **日期以 UTC 解讀**：yield trend 以 die 的 UTC 測試日期分組，尚未支援其他時區。
- **wafer 選單不受日期篩選影響**：日期範圍只作用在 yield trend 與 Pareto。
- **from 晚於 to 時，瀏覽器 console 會出現「Failed to load resource: 400」**：這是瀏覽器對 4xx 回應的預設紀錄，畫面會正確顯示錯誤狀態；前端刻意不攔截，讓後端驗證成為唯一的判斷依據。
- init script 只在 volume 為空時執行，改了 seed 必須 `docker compose down -v`。
- data-service 測試有上游套件的 deprecation warning（starlette 對 httpx），不影響結果。
