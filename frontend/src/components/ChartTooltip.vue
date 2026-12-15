<script setup lang="ts">
import { computed } from 'vue'

// Positioned inside the chart's relative wrapper; flips left near the right edge.
const props = defineProps<{ x: number; y: number; containerWidth: number }>()
const style = computed(() => {
  const flip = props.x > props.containerWidth - 180
  return {
    left: `${props.x}px`,
    top: `${props.y}px`,
    transform: flip ? 'translate(calc(-100% - 12px), -50%)' : 'translate(12px, -50%)',
  }
})
</script>

<template>
  <div class="tooltip" role="tooltip" :style="style"><slot /></div>
</template>

<style scoped>
.tooltip { position: absolute; pointer-events: none; z-index: 2; background: var(--surface); border: 1px solid var(--border); border-radius: 6px; box-shadow: 0 2px 8px rgba(0, 0, 0, 0.12); padding: 8px 10px; font-size: 12px; color: var(--text-2); white-space: nowrap; }
.tooltip :deep(strong) { color: var(--text); font-size: 14px; font-weight: 600; }
.tooltip :deep(.key) { display: inline-block; width: 12px; height: 2px; vertical-align: middle; margin-right: 6px; }
</style>
