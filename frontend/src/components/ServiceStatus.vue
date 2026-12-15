<script setup lang="ts">
import type { ServiceState } from '../api/health'

defineProps<{ name: string; status: ServiceState }>()
</script>

<template>
  <div class="status" :class="status.state" data-testid="service-status">
    <span class="dot" aria-hidden="true"></span>
    <span>{{ name }}</span>
    <span class="detail">
      <template v-if="status.state === 'loading'">checking…</template>
      <template v-else-if="status.state === 'up'">UP · v{{ status.data.version }}</template>
      <template v-else>DOWN ({{ status.error }})</template>
    </span>
  </div>
</template>

<style scoped>
.status { display: inline-flex; gap: 8px; align-items: center; font-size: 13px; color: var(--text); }
.dot { width: 8px; height: 8px; border-radius: 50%; background: var(--text-2); }
.up .dot { background: var(--good); }
.down .dot { background: var(--critical); }
.detail { color: var(--text-2); }
</style>
