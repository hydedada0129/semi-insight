<script setup lang="ts">
defineProps<{ title: string; endpoint: string; description: string }>()
</script>

<template>
  <section class="panel">
    <h2>{{ title }}</h2>
    <p>{{ description }}</p>
    <code>{{ endpoint }}</code>
    <div class="empty">Chart coming in a later milestone</div>
  </section>
</template>

<style scoped>
.panel { border: 1px solid var(--border); border-radius: 8px; padding: 16px; background: var(--surface); display: flex; flex-direction: column; gap: 8px; }
h2 { margin: 0; font-size: 16px; }
p { margin: 0; color: var(--muted); font-size: 14px; }
code { font-size: 12px; color: var(--muted); }
.empty { margin-top: 8px; height: 140px; border: 1px dashed var(--border); border-radius: 6px; display: grid; place-items: center; color: var(--muted); font-size: 13px; }
</style>
