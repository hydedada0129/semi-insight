<script setup lang="ts">
import { computed } from 'vue'
import type { LotSummary } from '../api/dashboard'

const props = defineProps<{ lots: LotSummary[] }>()
const from = defineModel<string>('from', { required: true })
const to = defineModel<string>('to', { required: true })
const lotId = defineModel<number | null>('lotId', { required: true })
const waferId = defineModel<number | null>('waferId', { required: true })

// Wafer choices follow the lot filter: one lot's wafers, or every wafer grouped by lot.
const waferGroups = computed(() =>
  lotId.value === null ? props.lots : props.lots.filter((l) => l.id === lotId.value),
)

function onLotChange(value: string) {
  const next = value === '' ? null : Number(value)
  lotId.value = next
  // Use `next`, not lotId.value: a defineModel ref only reflects the parent's update after re-render.
  const lot = props.lots.find((l) => l.id === next)
  if (lot && !lot.wafers.some((w) => w.id === waferId.value)) {
    waferId.value = lot.wafers[0]?.id ?? null
  }
}

function reset() {
  from.value = ''
  to.value = ''
  lotId.value = null
}
</script>

<template>
  <form class="filters" @submit.prevent>
    <label>
      <span>From</span>
      <input v-model="from" type="date" data-testid="filter-from" />
    </label>
    <label>
      <span>To</span>
      <input v-model="to" type="date" data-testid="filter-to" />
    </label>
    <label>
      <span>Lot</span>
      <select :value="lotId ?? ''" data-testid="filter-lot" @change="onLotChange(($event.target as HTMLSelectElement).value)">
        <option value="">All lots</option>
        <option v-for="lot in lots" :key="lot.id" :value="lot.id">{{ lot.lotCode }} · {{ lot.productCode }}</option>
      </select>
    </label>
    <label>
      <span>Wafer <small>(wafer map)</small></span>
      <select v-model="waferId" data-testid="filter-wafer">
        <optgroup v-for="lot in waferGroups" :key="lot.id" :label="lot.lotCode">
          <option v-for="w in lot.wafers" :key="w.id" :value="w.id">
            {{ lot.lotCode }} · W{{ String(w.waferNo).padStart(2, '0') }}
          </option>
        </optgroup>
      </select>
    </label>
    <button type="button" @click="reset">Reset</button>
  </form>
</template>

<style scoped>
.filters { display: flex; flex-wrap: wrap; gap: 12px; align-items: flex-end; }
label { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--text-2); }
small { font-size: 11px; }
input, select, button { font: inherit; font-size: 14px; color: var(--text); background: var(--surface); border: 1px solid var(--border); border-radius: 6px; padding: 6px 8px; min-height: 34px; box-sizing: border-box; }
button { cursor: pointer; padding: 6px 14px; }
button:hover { background: var(--hover); }
</style>
