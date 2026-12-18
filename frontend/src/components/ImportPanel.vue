<script setup lang="ts">
import { computed, ref } from 'vue'
import type { ApiError } from '../api/http'
import { uploadCsv, type ImportJob } from '../api/imports'
import { int } from '../format'

const emit = defineEmits<{ imported: [job: ImportJob] }>()

type PanelState = 'idle' | 'uploading' | 'success' | 'partial' | 'failed'

const input = ref<HTMLInputElement | null>(null)
const file = ref<File | null>(null)
const state = ref<PanelState>('idle')
const job = ref<ImportJob | null>(null)
const error = ref<ApiError | null>(null)

function onPick(e: Event) {
  file.value = (e.target as HTMLInputElement).files?.[0] ?? null
  state.value = 'idle'
  job.value = null
  error.value = null
}

async function upload() {
  if (!file.value) return
  state.value = 'uploading'
  const outcome = await uploadCsv(file.value)
  job.value = outcome.job
  if (outcome.ok) {
    error.value = null
    state.value = outcome.job.status === 'COMPLETED_WITH_REJECTIONS' ? 'partial' : 'success'
    emit('imported', outcome.job)
    file.value = null
    if (input.value) input.value.value = ''
  } else {
    error.value = outcome.error
    state.value = 'failed'
  }
}

const rejectionsShown = computed(() => job.value?.rejections ?? [])
const moreRejections = computed(() => (job.value ? job.value.rejectedRows - rejectionsShown.value.length : 0))
</script>

<template>
  <section class="card" data-testid="import-panel" :data-state="state">
    <header>
      <h2>Import test results</h2>
      <p class="subtitle">CSV with lot_code, product_code, wafer_no, die_x, die_y, bin_code, bin_name, tested_at · max 5 MB</p>
    </header>

    <form class="picker" @submit.prevent="upload">
      <input ref="input" type="file" accept=".csv,text/csv" data-testid="import-file" :disabled="state === 'uploading'" @change="onPick" />
      <button type="submit" :disabled="!file || state === 'uploading'" data-testid="import-submit">
        {{ state === 'uploading' ? 'Importing…' : 'Upload' }}
      </button>
    </form>

    <div v-if="state === 'uploading'" class="result" role="status">
      <span class="spinner" aria-hidden="true"></span>
      Uploading and cleaning {{ file?.name }}…
    </div>

    <div v-else-if="(state === 'success' || state === 'partial') && job" class="result" :class="state" role="status">
      <span class="icon" aria-hidden="true">{{ state === 'success' ? '✓' : '!' }}</span>
      <div class="text">
        <strong v-if="state === 'success'">Imported {{ job.lotCode }}</strong>
        <strong v-else>Imported {{ job.lotCode }} with rejected rows</strong>
        <p>
          <span data-testid="import-accepted">{{ int(job.acceptedRows) }}</span> accepted ·
          <span data-testid="import-rejected">{{ int(job.rejectedRows) }}</span> rejected ·
          {{ int(job.totalRows) }} rows · job #{{ job.id }} <code>{{ job.status }}</code>
        </p>
        <p class="hint">The dashboard below now shows {{ job.lotCode }}.</p>
      </div>
    </div>

    <div v-else-if="state === 'failed'" class="result failed" role="alert">
      <span class="icon" aria-hidden="true">✕</span>
      <div class="text">
        <strong>Import failed — nothing was imported</strong>
        <p>{{ error?.message }}</p>
        <p><code>{{ error?.code }}</code><template v-if="job"> · job #{{ job.id }} <code>{{ job.status }}</code></template></p>
      </div>
    </div>

    <div v-if="job && rejectionsShown.length > 0 && state !== 'uploading'" class="rejections" data-testid="import-rejections">
      <p class="summary">
        Rejected rows by reason:
        <span v-for="r in job.rejectionSummary" :key="r.reason" class="chip">{{ r.reason }} × {{ r.count }}</span>
      </p>
      <table>
        <thead><tr><th class="num">Line</th><th>Reason</th><th>Detail</th></tr></thead>
        <tbody>
          <tr v-for="r in rejectionsShown" :key="r.rowNumber">
            <td class="num">{{ r.rowNumber }}</td><td><code>{{ r.reason }}</code></td><td>{{ r.message }}</td>
          </tr>
        </tbody>
      </table>
      <p v-if="moreRejections > 0" class="hint">…and {{ int(moreRejections) }} more (GET /api/imports/{{ job.id }})</p>
    </div>
  </section>
</template>

<style scoped>
.card { background: var(--surface); border: 1px solid var(--border); border-radius: 10px; padding: 16px 18px; display: flex; flex-direction: column; gap: 12px; }
h2 { margin: 0; font-size: 15px; font-weight: 600; }
.subtitle { margin: 2px 0 0; font-size: 13px; color: var(--text-2); }
.picker { display: flex; gap: 12px; align-items: center; flex-wrap: wrap; }
input[type='file'] { font: inherit; font-size: 14px; color: var(--text); }
button { font: inherit; font-size: 14px; color: var(--text); background: var(--surface); border: 1px solid var(--border); border-radius: 6px; padding: 6px 14px; min-height: 34px; cursor: pointer; }
button:disabled { opacity: 0.5; cursor: default; }
button:not(:disabled):hover { background: var(--hover); }
.result { display: flex; gap: 12px; align-items: flex-start; font-size: 14px; color: var(--text-2); }
.result .text p { margin: 2px 0; }
.result strong { color: var(--text); }
.icon { width: 24px; height: 24px; border-radius: 50%; display: grid; place-items: center; font-weight: 700; font-size: 13px; flex: none; border: 1.5px solid currentColor; }
.success .icon { color: var(--good); }
.partial .icon { color: var(--warning); }
.failed .icon { color: var(--critical); }
.hint { font-size: 12px; }
code { font-size: 12px; }
.spinner { width: 16px; height: 16px; border: 2px solid var(--grid); border-top-color: var(--text-2); border-radius: 50%; animation: spin 0.8s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
.rejections .summary { margin: 0 0 8px; font-size: 13px; color: var(--text-2); display: flex; gap: 6px; flex-wrap: wrap; align-items: center; }
.chip { border: 1px solid var(--border); border-radius: 999px; padding: 1px 8px; font-size: 12px; color: var(--text); }
table { border-collapse: collapse; width: 100%; font-size: 13px; }
th, td { text-align: left; padding: 4px 8px; border-bottom: 1px solid var(--grid); }
th { color: var(--text-2); font-weight: 500; }
.num { text-align: right; font-variant-numeric: tabular-nums; width: 48px; }
@media (prefers-reduced-motion: reduce) { .spinner { animation: none; } }
</style>
