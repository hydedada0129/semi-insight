import { getJson } from './http'

// Types mirror docs/api-contract.md. Percentages arrive already computed by the backend.

export interface WaferRef {
  id: number
  waferNo: number
}

export interface LotSummary {
  id: number
  lotCode: string
  productCode: string
  testedAt: string
  wafers: WaferRef[]
}

export interface YieldPoint {
  date: string
  yield: number
  totalDies: number
  passedDies: number
}

export interface BinParetoItem {
  binCode: number
  binName: string
  count: number
  percent: number
  cumulativePercent: number
}

export interface BinPareto {
  lotId: number | null
  totalFailures: number
  items: BinParetoItem[]
}

export interface Die {
  x: number
  y: number
  binCode: number
  binName: string
  passed: boolean
}

export interface WaferMap {
  waferId: number
  lotId: number
  lotCode: string
  waferNo: number
  gridX: number
  gridY: number
  totalDies: number
  passedDies: number
  yield: number
  dies: Die[]
}

export interface DashboardFilter {
  lotId: number | null
  from: string // YYYY-MM-DD or ''
  to: string
}

export const fetchLots = () => getJson<LotSummary[]>('/api/lots')

export const fetchYieldTrend = (f: DashboardFilter) =>
  getJson<YieldPoint[]>('/api/dashboard/yield-trend', { lotId: f.lotId, from: f.from, to: f.to })

export const fetchBinPareto = (f: DashboardFilter) =>
  getJson<BinPareto>('/api/dashboard/bin-pareto', { lotId: f.lotId, from: f.from, to: f.to })

export const fetchWaferMap = (waferId: number) =>
  getJson<WaferMap>('/api/dashboard/wafer-map', { waferId })
