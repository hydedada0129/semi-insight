<script setup lang="ts">
import { computed, ref } from 'vue'
import type { YieldPoint } from '../../api/dashboard'
import { useElementWidth } from '../../composables/useElementWidth'
import { int, pct, shortDate } from '../../format'
import ChartTooltip from '../ChartTooltip.vue'

const props = defineProps<{ points: YieldPoint[] }>()

const wrap = ref<HTMLElement | null>(null)
const width = useElementWidth(wrap)
const HEIGHT = 260
const M = { top: 16, right: 72, bottom: 28, left: 44 }

const plotW = computed(() => Math.max(width.value - M.left - M.right, 50))
const plotH = HEIGHT - M.top - M.bottom

// Y domain: from a clean step below the lowest yield up to 100%.
const yScale = computed(() => {
  const min = Math.min(...props.points.map((p) => p.yield))
  const range = 100 - min
  const step = range <= 8 ? 2 : range <= 20 ? 5 : range <= 50 ? 10 : 20
  const lo = Math.max(0, Math.floor((min - step / 2) / step) * step)
  const ticks: number[] = []
  for (let t = lo; t <= 100; t += step) ticks.push(t)
  return { lo, ticks, y: (v: number) => M.top + plotH - ((v - lo) / (100 - lo)) * plotH }
})

// X: time scale over calendar dates; a single point sits in the middle.
const xOf = computed(() => {
  const ts = props.points.map((p) => Date.parse(p.date))
  const t0 = Math.min(...ts)
  const t1 = Math.max(...ts)
  return (date: string) =>
    t1 === t0 ? M.left + plotW.value / 2 : M.left + ((Date.parse(date) - t0) / (t1 - t0)) * plotW.value
})

const coords = computed(() =>
  props.points.map((p) => ({ p, x: xOf.value(p.date), y: yScale.value.y(p.yield) })),
)
const linePath = computed(() => coords.value.map((c, i) => `${i ? 'L' : 'M'}${c.x},${c.y}`).join(''))

// Thin out x-axis labels so they never collide (~64px per label).
const xLabelEvery = computed(() => Math.max(1, Math.ceil(coords.value.length / Math.max(1, Math.floor(plotW.value / 64)))))

// Direct labels: the latest point and the lowest point (the story), never every point.
const labelled = computed(() => {
  const last = coords.value.length - 1
  let minI = 0
  coords.value.forEach((c, i) => { if (c.p.yield < coords.value[minI]!.p.yield) minI = i })
  return new Set([last, minI])
})

const active = ref<number | null>(null)
function onMove(e: PointerEvent) {
  const box = (e.currentTarget as SVGElement).getBoundingClientRect()
  const mx = e.clientX - box.left
  let best = 0
  coords.value.forEach((c, i) => { if (Math.abs(c.x - mx) < Math.abs(coords.value[best]!.x - mx)) best = i })
  active.value = best
}
function onKey(e: KeyboardEvent) {
  const n = coords.value.length
  if (e.key === 'ArrowRight') active.value = Math.min(n - 1, (active.value ?? -1) + 1)
  else if (e.key === 'ArrowLeft') active.value = Math.max(0, (active.value ?? n) - 1)
  else return
  e.preventDefault()
}
const activeCoord = computed(() => (active.value === null ? null : coords.value[active.value] ?? null))
</script>

<template>
  <div ref="wrap" class="wrap">
    <svg
      :width="width" :height="HEIGHT" role="img" tabindex="0"
      :aria-label="`Yield trend, ${points.length} points. Use left and right arrow keys to read values.`"
      @pointermove="onMove" @pointerleave="active = null" @focus="active ??= points.length - 1" @blur="active = null" @keydown="onKey"
    >
      <g class="grid">
        <g v-for="t in yScale.ticks" :key="t">
          <line :x1="M.left" :x2="M.left + plotW" :y1="yScale.y(t)" :y2="yScale.y(t)" />
          <text :x="M.left - 8" :y="yScale.y(t)" text-anchor="end" dominant-baseline="middle">{{ t }}%</text>
        </g>
      </g>
      <line class="axis" :x1="M.left" :x2="M.left + plotW" :y1="M.top + plotH" :y2="M.top + plotH" />
      <g class="x-labels">
        <text
          v-for="(c, i) in coords" v-show="i % xLabelEvery === 0 || i === coords.length - 1" :key="c.p.date"
          :x="c.x" :y="HEIGHT - 8" text-anchor="middle"
        >{{ shortDate(c.p.date) }}</text>
      </g>

      <line v-if="activeCoord" class="crosshair" :x1="activeCoord.x" :x2="activeCoord.x" :y1="M.top" :y2="M.top + plotH" />
      <path class="line" :d="linePath" />
      <circle v-for="(c, i) in coords" :key="c.p.date" class="dot" :class="{ active: i === active }" :cx="c.x" :cy="c.y" r="4" />

      <g class="direct-labels">
        <template v-for="(c, i) in coords" :key="c.p.date">
          <text v-if="labelled.has(i)" :x="c.x + 8" :y="c.y + (i === coords.length - 1 ? 0 : 16)" dominant-baseline="middle">
            {{ pct(c.p.yield) }}
          </text>
        </template>
      </g>
    </svg>

    <ChartTooltip v-if="activeCoord" :x="activeCoord.x" :y="activeCoord.y" :container-width="width">
      <div>{{ activeCoord.p.date }}</div>
      <div><span class="key" style="background: var(--series-1)"></span><strong>{{ pct(activeCoord.p.yield) }}</strong> yield</div>
      <div>{{ int(activeCoord.p.passedDies) }} / {{ int(activeCoord.p.totalDies) }} dies passed</div>
    </ChartTooltip>
  </div>
</template>

<style scoped>
.wrap { position: relative; width: 100%; }
svg { display: block; overflow: visible; }
svg:focus-visible { outline: 2px solid var(--series-1); outline-offset: 4px; border-radius: 4px; }
.grid line { stroke: var(--grid); stroke-width: 1; }
.grid text, .x-labels text { fill: var(--text-2); font-size: 11px; font-variant-numeric: tabular-nums; }
.axis { stroke: var(--axis); stroke-width: 1; }
.crosshair { stroke: var(--axis); stroke-width: 1; }
.line { fill: none; stroke: var(--series-1); stroke-width: 2; stroke-linejoin: round; stroke-linecap: round; }
.dot { fill: var(--series-1); stroke: var(--surface); stroke-width: 2; }
.dot.active { r: 6; }
.direct-labels text { fill: var(--text); font-size: 12px; font-weight: 600; }
</style>
