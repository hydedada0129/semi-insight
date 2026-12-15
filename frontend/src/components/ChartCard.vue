<script setup lang="ts">
import type { ApiError } from '../api/http'
import type { RemoteState } from '../composables/useRemote'

defineProps<{
  title: string
  subtitle?: string
  state: RemoteState
  refreshing?: boolean
  error?: ApiError | null
  emptyText: string
}>()
</script>

<template>
  <section class="card" :data-state="state">
    <header>
      <h2>{{ title }}</h2>
      <p v-if="subtitle" class="subtitle">{{ subtitle }}</p>
    </header>

    <div v-if="state === 'loading'" class="state" role="status">
      <span class="spinner" aria-hidden="true"></span> Loading…
    </div>

    <div v-else-if="state === 'error'" class="state error" role="alert">
      <span class="icon" aria-hidden="true">!</span>
      <div>
        <strong>Couldn't load this chart</strong>
        <p>{{ error?.message }}</p>
        <code>{{ error?.code }}</code>
      </div>
    </div>

    <div v-else-if="state === 'empty'" class="state empty" role="status">
      <span class="icon" aria-hidden="true">∅</span>
      <div>
        <strong>No data</strong>
        <p>{{ emptyText }}</p>
      </div>
    </div>

    <template v-else>
      <div class="body" :class="{ refreshing }" :aria-busy="refreshing">
        <slot />
      </div>
      <details v-if="$slots.table" class="table-view">
        <summary>Table view</summary>
        <div class="table-scroll"><slot name="table" /></div>
      </details>
    </template>
  </section>
</template>

<style scoped>
.card { background: var(--surface); border: 1px solid var(--border); border-radius: 10px; padding: 16px 18px; display: flex; flex-direction: column; gap: 12px; min-width: 0; }
header h2 { margin: 0; font-size: 15px; font-weight: 600; }
.subtitle { margin: 2px 0 0; font-size: 13px; color: var(--text-2); }
.state { min-height: 220px; display: flex; align-items: center; justify-content: center; gap: 12px; color: var(--text-2); font-size: 14px; text-align: left; }
.state p { margin: 2px 0; }
.state strong { color: var(--text); }
.state code { font-size: 12px; }
.icon { width: 28px; height: 28px; border-radius: 50%; display: grid; place-items: center; font-weight: 700; flex: none; border: 1.5px solid currentColor; }
.error .icon { color: var(--critical); }
.spinner { width: 16px; height: 16px; border: 2px solid var(--grid); border-top-color: var(--text-2); border-radius: 50%; animation: spin 0.8s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
.body { transition: opacity 0.15s; }
.body.refreshing { opacity: 0.5; }
.table-view summary { cursor: pointer; font-size: 13px; color: var(--text-2); }
.table-scroll { max-height: 260px; overflow: auto; margin-top: 8px; }
.table-scroll :deep(table) { border-collapse: collapse; width: 100%; font-size: 13px; font-variant-numeric: tabular-nums; }
.table-scroll :deep(th), .table-scroll :deep(td) { text-align: left; padding: 4px 8px; border-bottom: 1px solid var(--grid); }
.table-scroll :deep(th) { color: var(--text-2); font-weight: 500; position: sticky; top: 0; background: var(--surface); }
.table-scroll :deep(td.num), .table-scroll :deep(th.num) { text-align: right; }
@media (prefers-reduced-motion: reduce) { .spinner { animation: none; } }
</style>
