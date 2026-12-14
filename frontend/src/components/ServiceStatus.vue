<script setup lang="ts">
import type { ServiceState } from '../api/health'

defineProps<{ name: string; endpoint: string; status: ServiceState }>()
</script>

<template>
  <div class="status" :class="status.state" data-testid="service-status">
    <span class="dot" aria-hidden="true"></span>
    <div>
      <div class="name">{{ name }}</div>
      <div class="detail">
        <code>{{ endpoint }}</code>
        <template v-if="status.state === 'loading'"> · checking…</template>
        <template v-else-if="status.state === 'up'"> · UP (v{{ status.data.version }})</template>
        <template v-else> · DOWN ({{ status.error }})</template>
      </div>
    </div>
  </div>
</template>

<style scoped>
.status { display: flex; gap: 10px; align-items: center; padding: 10px 14px; border: 1px solid var(--border); border-radius: 8px; background: var(--surface); }
.dot { width: 10px; height: 10px; border-radius: 50%; background: var(--muted); flex: none; }
.up .dot { background: var(--ok); }
.down .dot { background: var(--bad); }
.name { font-weight: 600; }
.detail { font-size: 13px; color: var(--muted); }
</style>
