<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import {
  fetchBinPareto, fetchLots, fetchWaferMap, fetchYieldTrend,
  type DashboardFilter, type LotSummary,
} from './api/dashboard'
import { checkHealth, type ServiceState } from './api/health'
import type { ImportJob } from './api/imports'
import { useRemote } from './composables/useRemote'
import { int, pct, shortDate } from './format'
import ChartCard from './components/ChartCard.vue'
import FilterBar from './components/FilterBar.vue'
import ImportPanel from './components/ImportPanel.vue'
import ServiceStatus from './components/ServiceStatus.vue'
import YieldTrendChart from './components/charts/YieldTrendChart.vue'
import BinParetoChart from './components/charts/BinParetoChart.vue'
import WaferMapChart from './components/charts/WaferMapChart.vue'

// ---- filter state (one row, scopes everything below it) ----
const from = ref('')
const to = ref('')
const lotId = ref<number | null>(null)
const waferId = ref<number | null>(null)
const filter = computed<DashboardFilter>(() => ({ lotId: lotId.value, from: from.value, to: to.value }))

// ---- data ----
const health = ref<ServiceState>({ state: 'loading' })
const lots = useRemote(fetchLots, (d) => d.length === 0)
const trend = useRemote(() => fetchYieldTrend(filter.value), (d) => d.length === 0)
const pareto = useRemote(() => fetchBinPareto(filter.value), (d) => d.items.length === 0)
const wafer = useRemote(() => fetchWaferMap(waferId.value!), (d) => d.dies.length === 0)

const lotList = computed<LotSummary[]>(() => lots.data.value ?? [])
const lotLabel = computed(() => lotList.value.find((l) => l.id === lotId.value)?.lotCode ?? 'All lots')
const rangeLabel = computed(() =>
  from.value || to.value ? `${from.value || '…'} → ${to.value || '…'}` : 'all dates',
)

// Show the failure count only when a response arrived; an error must not read as "0 failing dies".
const paretoSubtitle = computed(() => {
  const scope = `${lotLabel.value} · ${rangeLabel.value}`
  return pareto.data.value ? `${int(pareto.data.value.totalFailures)} failing dies · ${scope}` : scope
})

watch(filter, () => { trend.run(); pareto.run() })
watch(waferId, (id) => { if (id !== null) wafer.run() })

// After an import: reload the lot list, then point every chart at the new lot
// (dates cleared so the new lot's test date is inside the range).
async function onImported(job: ImportJob) {
  await lots.run()
  const lot = lotList.value.find((l) => l.id === job.lotId)
  from.value = ''
  to.value = ''
  lotId.value = lot?.id ?? null
  waferId.value = lot?.wafers[0]?.id ?? waferId.value
}

onMounted(async () => {
  checkHealth().then((h) => (health.value = h))
  trend.run()
  pareto.run()
  await lots.run()
  // Default wafer: the first wafer of the first lot returned by the API.
  waferId.value = lotList.value[0]?.wafers[0]?.id ?? null
})
</script>

<template>
  <header class="topbar">
    <h1>SemiInsight</h1>
    <span class="tag">Semiconductor yield analytics</span>
    <ServiceStatus class="health" name="Backend" :status="health" />
  </header>

  <main>
    <div v-if="lots.state.value === 'error'" class="banner" role="alert">
      Couldn't load lots ({{ lots.error.value?.code }}): {{ lots.error.value?.message }}
    </div>
    <ImportPanel @imported="onImported" />
    <FilterBar v-model:from="from" v-model:to="to" v-model:lot-id="lotId" v-model:wafer-id="waferId" :lots="lotList" />

    <ChartCard
      title="Yield trend" :subtitle="`Daily die yield · ${lotLabel} · ${rangeLabel}`"
      :state="trend.state.value" :refreshing="trend.refreshing.value" :error="trend.error.value"
      empty-text="No test results in this date range. Widen the range or pick another lot."
      data-testid="card-yield-trend"
    >
      <YieldTrendChart :points="trend.data.value ?? []" />
      <template #table>
        <table>
          <thead><tr><th>Date</th><th class="num">Yield</th><th class="num">Passed</th><th class="num">Total dies</th></tr></thead>
          <tbody>
            <tr v-for="p in trend.data.value ?? []" :key="p.date">
              <td>{{ p.date }} ({{ shortDate(p.date) }})</td><td class="num">{{ pct(p.yield) }}</td>
              <td class="num">{{ int(p.passedDies) }}</td><td class="num">{{ int(p.totalDies) }}</td>
            </tr>
          </tbody>
        </table>
      </template>
    </ChartCard>

    <div class="row">
      <ChartCard
        title="Bin Pareto"
        :subtitle="paretoSubtitle"
        :state="pareto.state.value" :refreshing="pareto.refreshing.value" :error="pareto.error.value"
        empty-text="No failing dies for this selection."
        data-testid="card-bin-pareto"
      >
        <BinParetoChart :items="pareto.data.value?.items ?? []" />
        <template #table>
          <table>
            <thead><tr><th>Bin</th><th>Name</th><th class="num">Count</th><th class="num">Share</th><th class="num">Cumulative</th></tr></thead>
            <tbody>
              <tr v-for="it in pareto.data.value?.items ?? []" :key="it.binCode">
                <td>{{ it.binCode }}</td><td>{{ it.binName }}</td><td class="num">{{ int(it.count) }}</td>
                <td class="num">{{ pct(it.percent) }}</td><td class="num">{{ pct(it.cumulativePercent) }}</td>
              </tr>
            </tbody>
          </table>
        </template>
      </ChartCard>

      <ChartCard
        title="Wafer map" subtitle="Pass / fail per die (selected wafer)"
        :state="wafer.state.value" :refreshing="wafer.refreshing.value" :error="wafer.error.value"
        empty-text="This wafer has no die results."
        data-testid="card-wafer-map"
      >
        <WaferMapChart v-if="wafer.data.value" :wafer="wafer.data.value" />
        <template #table>
          <table>
            <thead><tr><th class="num">X</th><th class="num">Y</th><th>Result</th><th>Bin</th></tr></thead>
            <tbody>
              <tr v-for="d in wafer.data.value?.dies ?? []" :key="`${d.x},${d.y}`">
                <td class="num">{{ d.x }}</td><td class="num">{{ d.y }}</td>
                <td>{{ d.passed ? '✓ Pass' : '✕ Fail' }}</td><td>{{ d.binCode }} · {{ d.binName }}</td>
              </tr>
            </tbody>
          </table>
        </template>
      </ChartCard>
    </div>
  </main>
</template>

<style scoped>
.topbar { display: flex; align-items: baseline; gap: 16px; padding: 14px 24px; border-bottom: 1px solid var(--border); background: var(--surface); }
h1 { margin: 0; font-size: 20px; }
.tag { color: var(--text-2); font-size: 14px; }
.health { margin-left: auto; align-self: center; }
main { padding: 20px 24px 40px; display: flex; flex-direction: column; gap: 16px; max-width: 1200px; margin: 0 auto; }
.row { display: grid; grid-template-columns: repeat(auto-fit, minmax(420px, 1fr)); gap: 16px; align-items: start; }
.banner { border: 1px solid var(--critical); border-radius: 8px; padding: 10px 14px; color: var(--text); background: var(--surface); }
</style>
