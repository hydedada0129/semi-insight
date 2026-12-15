<script setup lang="ts">
import { computed, ref } from 'vue'
import type { BinParetoItem } from '../../api/dashboard'
import { useElementWidth } from '../../composables/useElementWidth'
import { int, pct } from '../../format'
import ChartTooltip from '../ChartTooltip.vue'

/**
 * Pareto on ONE 0–100% axis: bars = each bin's share of failures, line = cumulative share.
 * (No second y-axis for raw counts; counts are the bar-tip labels, tooltip and table.)
 */
const props = defineProps<{ items: BinParetoItem[] }>()

const wrap = ref<HTMLElement | null>(null)
const width = useElementWidth(wrap)
const HEIGHT = 280
const M = { top: 16, right: 44, bottom: 58, left: 44 }
const REFERENCE = 80 // classic Pareto "vital few" cut-off

const plotW = computed(() => Math.max(width.value - M.left - M.right, 50))
const plotH = HEIGHT - M.top - M.bottom
const y = (v: number) => M.top + plotH - (v / 100) * plotH
const ticks = [0, 20, 40, 60, 80, 100]

const band = computed(() => plotW.value / props.items.length)
const barW = computed(() => Math.min(24, band.value * 0.6))
const cx = (i: number) => M.left + band.value * (i + 0.5)

// Bar path: square at the baseline, 4px rounded data-end.
function barPath(i: number, value: number) {
  const x0 = cx(i) - barW.value / 2
  const x1 = x0 + barW.value
  const top = y(value)
  const base = y(0)
  const r = Math.min(4, (base - top) / 2, barW.value / 2)
  return `M${x0},${base}V${top + r}Q${x0},${top} ${x0 + r},${top}H${x1 - r}Q${x1},${top} ${x1},${top + r}V${base}Z`
}

const cumPath = computed(() =>
  props.items.map((it, i) => `${i ? 'L' : 'M'}${cx(i)},${y(it.cumulativePercent)}`).join(''),
)

// Names wrap at '_' (EDGE_DEFECT -> EDGE / DEFECT). If the longest part still won't fit its
// band (~6.6px per char at 11px), show the bin code; the full name stays in tooltip and table.
const shortLabels = computed(() => {
  const longest = Math.max(...props.items.flatMap((it) => it.binName.split('_').map((w) => w.length)))
  return band.value < longest * 6.6 + 8
})
const labelLines = (it: BinParetoItem) => (shortLabels.value ? [`B${it.binCode}`] : it.binName.split('_'))

const active = ref<number | null>(null)
const activeItem = computed(() => (active.value === null ? null : props.items[active.value] ?? null))
</script>

<template>
  <div ref="wrap" class="wrap">
    <div class="legend" aria-hidden="true">
      <span><i class="swatch"></i>Share of failures</span>
      <span><i class="line-key"></i>Cumulative %</span>
    </div>
    <svg :width="width" :height="HEIGHT" role="img" :aria-label="`Bin Pareto with ${items.length} failure bins`" @pointerleave="active = null">
      <g class="grid">
        <g v-for="t in ticks" :key="t">
          <line :x1="M.left" :x2="M.left + plotW" :y1="y(t)" :y2="y(t)" />
          <text :x="M.left - 8" :y="y(t)" text-anchor="end" dominant-baseline="middle">{{ t }}%</text>
        </g>
      </g>
      <line class="axis" :x1="M.left" :x2="M.left + plotW" :y1="y(0)" :y2="y(0)" />

      <g class="bars">
        <path v-for="(it, i) in items" :key="it.binCode" :d="barPath(i, it.percent)" :class="{ active: i === active }" />
      </g>

      <!-- Reference line over bars, under the data line. -->
      <line class="reference" :x1="M.left" :x2="M.left + plotW" :y1="y(REFERENCE)" :y2="y(REFERENCE)" />
      <text class="reference-label" :x="M.left + plotW + 6" :y="y(REFERENCE)" dominant-baseline="middle">{{ REFERENCE }}%</text>

      <path class="cum-line" :d="cumPath" />
      <circle v-for="(it, i) in items" :key="it.binCode" class="cum-dot" :cx="cx(i)" :cy="y(it.cumulativePercent)" r="4" />

      <g class="x-labels">
        <text v-for="(it, i) in items" :key="it.binCode" :x="cx(i)" :y="y(0) + 16" text-anchor="middle">
          <tspan v-for="(line, j) in labelLines(it)" :key="j" :x="cx(i)" :dy="j ? 13 : 0">{{ line }}</tspan>
        </text>
      </g>
      <!-- Count per bin under its name: the cumulative dot sits on the first bar's tip, so tip labels would collide. -->
      <g class="count-labels">
        <text v-for="(it, i) in items" :key="it.binCode" :x="cx(i)" :y="HEIGHT - 8" text-anchor="middle">n={{ int(it.count) }}</text>
      </g>

      <!-- Hit targets: the whole column band, bigger than the bar. -->
      <rect
        v-for="(it, i) in items" :key="it.binCode" class="hit" tabindex="0"
        :x="M.left + band * i" :y="M.top" :width="band" :height="plotH"
        :aria-label="`${it.binName}: ${it.count} dies, ${pct(it.percent)}, cumulative ${pct(it.cumulativePercent)}`"
        @pointerenter="active = i" @focus="active = i" @blur="active = null"
      />
    </svg>

    <ChartTooltip v-if="activeItem && active !== null" :x="cx(active)" :y="y(activeItem.percent)" :container-width="width">
      <div>Bin {{ activeItem.binCode }} · {{ activeItem.binName }}</div>
      <div><strong>{{ int(activeItem.count) }}</strong> failing dies</div>
      <div><span class="key" style="background: var(--series-1)"></span>{{ pct(activeItem.percent) }} of failures</div>
      <div><span class="key" style="background: var(--series-2)"></span>{{ pct(activeItem.cumulativePercent) }} cumulative</div>
    </ChartTooltip>
  </div>
</template>

<style scoped>
.wrap { position: relative; width: 100%; }
svg { display: block; overflow: visible; }
.legend { display: flex; gap: 16px; font-size: 12px; color: var(--text-2); margin-bottom: 4px; }
.legend span { display: inline-flex; align-items: center; gap: 6px; }
.swatch { width: 10px; height: 10px; border-radius: 2px; background: var(--series-1); }
.line-key { width: 14px; height: 2px; background: var(--series-2); }
.grid line { stroke: var(--grid); stroke-width: 1; }
.grid text, .x-labels text { fill: var(--text-2); font-size: 11px; font-variant-numeric: tabular-nums; }
.axis { stroke: var(--axis); stroke-width: 1; }
.bars path { fill: var(--series-1); transition: opacity 0.1s; }
.bars path.active { opacity: 0.75; }
.count-labels text { fill: var(--text); font-size: 11px; font-weight: 600; font-variant-numeric: tabular-nums; }
.reference { stroke: var(--text-2); stroke-width: 1.5; stroke-dasharray: 6 4; }
.reference-label { fill: var(--text-2); font-size: 11px; }
.cum-line { fill: none; stroke: var(--series-2); stroke-width: 2; stroke-linejoin: round; stroke-linecap: round; }
.cum-dot { fill: var(--series-2); stroke: var(--surface); stroke-width: 2; }
.hit { fill: transparent; outline: none; }
.hit:focus-visible { stroke: var(--series-1); stroke-width: 1; }
</style>
