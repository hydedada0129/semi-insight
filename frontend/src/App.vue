<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { checkHealth, type ServiceState } from './api/health'
import ServiceStatus from './components/ServiceStatus.vue'
import PanelPlaceholder from './components/PanelPlaceholder.vue'

const backend = ref<ServiceState>({ state: 'loading' })
const dataService = ref<ServiceState>({ state: 'loading' })

async function refresh() {
  backend.value = { state: 'loading' }
  dataService.value = { state: 'loading' }
  ;[backend.value, dataService.value] = await Promise.all([
    checkHealth('/api/health'),
    checkHealth('/data-api/health'),
  ])
}

onMounted(refresh)

const panels = [
  { title: 'Yield Trend', endpoint: 'GET /api/dashboard/yield-trend', description: 'Daily yield (%) per lot over a date range.' },
  { title: 'Bin Pareto', endpoint: 'GET /api/dashboard/bin-pareto', description: 'Failure bins ranked by count for a lot.' },
  { title: 'Wafer Map', endpoint: 'GET /api/dashboard/wafer-map', description: 'Per-die bin result laid out on the wafer.' },
]
</script>

<template>
  <header>
    <h1>SemiInsight</h1>
    <span class="tag">Semiconductor Yield Analytics · Day 1 skeleton</span>
  </header>

  <main>
    <section class="services">
      <ServiceStatus name="Backend (Spring Boot)" endpoint="/api/health" :status="backend" />
      <ServiceStatus name="Data service (FastAPI)" endpoint="/data-api/health" :status="dataService" />
      <button type="button" @click="refresh">Re-check</button>
    </section>

    <section class="import">
      <h2>CSV Import</h2>
      <p>Upload → backend validation → Python ETL. Planned: <code>POST /api/imports</code>.</p>
      <input type="file" accept=".csv" disabled />
    </section>

    <section class="panels">
      <PanelPlaceholder v-for="p in panels" :key="p.title" v-bind="p" />
    </section>
  </main>
</template>

<style scoped>
header { display: flex; align-items: baseline; gap: 16px; padding: 16px 24px; border-bottom: 1px solid var(--border); background: var(--surface); }
h1 { margin: 0; font-size: 22px; }
.tag { color: var(--muted); font-size: 14px; }
main { padding: 24px; display: flex; flex-direction: column; gap: 24px; max-width: 1200px; margin: 0 auto; }
.services { display: flex; gap: 12px; flex-wrap: wrap; align-items: center; }
.import { border: 1px solid var(--border); border-radius: 8px; padding: 16px; background: var(--surface); }
.import h2 { margin: 0 0 6px; font-size: 16px; }
.import p { margin: 0 0 10px; color: var(--muted); font-size: 14px; }
.panels { display: grid; grid-template-columns: repeat(auto-fit, minmax(300px, 1fr)); gap: 16px; }
button { padding: 8px 14px; border-radius: 6px; border: 1px solid var(--border); background: var(--surface); cursor: pointer; }
</style>
