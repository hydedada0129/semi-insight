<script setup lang="ts">
import { computed, ref } from 'vue'
import type { Die, WaferMap } from '../../api/dashboard'
import { useElementWidth } from '../../composables/useElementWidth'
import { int, pct } from '../../format'
import ChartTooltip from '../ChartTooltip.vue'

/**
 * Die-level pass/fail grid. Pass is a light tint and fail is solid critical red,
 * so the two differ in lightness as well as hue (readable with color-vision deficiency).
 */
const props = defineProps<{ wafer: WaferMap }>()

const wrap = ref<HTMLElement | null>(null)
const width = useElementWidth(wrap)
const GAP = 2

const cell = computed(() =>
  Math.max(8, Math.min(26, Math.floor(Math.min(width.value, 440) / (props.wafer.gridX + 2)))),
)
// Padding leaves room for the outline circle, which must clear the corners of edge dies.
const PAD = computed(() => Math.ceil(cell.value * 0.9) + 4)
const size = computed(() => ({ w: props.wafer.gridX * cell.value + 2 * PAD.value, h: props.wafer.gridY * cell.value + 2 * PAD.value }))
const failCount = computed(() => props.wafer.totalDies - props.wafer.passedDies)

const active = ref<Die | null>(null)
const tipPos = computed(() =>
  active.value
    ? { x: PAD.value + (active.value.x + 0.5) * cell.value, y: PAD.value + (active.value.y + 0.5) * cell.value }
    : null,
)
</script>

<template>
  <div ref="wrap" class="wrap">
    <div class="stats">
      <span><strong data-testid="wafer-yield">{{ pct(wafer.yield) }}</strong> yield</span>
      <span>{{ wafer.lotCode }} · W{{ String(wafer.waferNo).padStart(2, '0') }}</span>
      <span>{{ int(wafer.totalDies) }} dies</span>
    </div>
    <div class="legend">
      <span><i class="swatch pass"></i>✓ Pass <b>{{ int(wafer.passedDies) }}</b></span>
      <span><i class="swatch fail"></i>✕ Fail <b>{{ int(failCount) }}</b></span>
    </div>

    <div class="map" :style="{ width: `${size.w}px` }">
      <svg
        :width="size.w" :height="size.h" role="img"
        :aria-label="`Wafer map ${wafer.lotCode} wafer ${wafer.waferNo}: ${wafer.passedDies} pass, ${failCount} fail`"
        @pointerleave="active = null"
      >
        <circle
          class="outline"
          :cx="size.w / 2" :cy="size.h / 2"
          :r="(Math.min(wafer.gridX, wafer.gridY) / 2 + 0.8) * cell"
        />
        <rect
          v-for="d in wafer.dies" :key="`${d.x},${d.y}`"
          :class="['die', d.passed ? 'pass' : 'fail', { active: d === active }]"
          :x="PAD + d.x * cell + GAP / 2" :y="PAD + d.y * cell + GAP / 2"
          :width="cell - GAP" :height="cell - GAP" rx="2"
          @pointerenter="active = d"
        />
      </svg>
      <ChartTooltip v-if="active && tipPos" :x="tipPos.x" :y="tipPos.y" :container-width="size.w">
        <div>Die ({{ active.x }}, {{ active.y }})</div>
        <div><strong>{{ active.passed ? '✓ Pass' : '✕ Fail' }}</strong></div>
        <div>Bin {{ active.binCode }} · {{ active.binName }}</div>
      </ChartTooltip>
    </div>
  </div>
</template>

<style scoped>
.wrap { width: 100%; display: flex; flex-direction: column; align-items: center; gap: 8px; }
.stats { display: flex; gap: 16px; align-items: baseline; font-size: 13px; color: var(--text-2); flex-wrap: wrap; justify-content: center; }
.stats strong { font-size: 20px; color: var(--text); font-weight: 600; }
.legend { display: flex; gap: 16px; font-size: 12px; color: var(--text-2); }
.legend span { display: inline-flex; align-items: center; gap: 6px; }
.legend b { color: var(--text); font-weight: 600; font-variant-numeric: tabular-nums; }
.swatch { width: 10px; height: 10px; border-radius: 2px; }
.swatch.pass, .die.pass { fill: var(--pass); background: var(--pass); }
.swatch.fail, .die.fail { fill: var(--critical); background: var(--critical); }
.map { position: relative; }
svg { display: block; }
.outline { fill: none; stroke: var(--axis); stroke-width: 1; }
.die.active { stroke: var(--text); stroke-width: 1.5; }
</style>
