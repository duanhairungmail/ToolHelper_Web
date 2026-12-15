<script setup>
import BaseIcon from './ApiValidationIcon.vue'
defineProps({name: String, size: {type: Number, default: 17}})
const paths = {
  folder: 'M2.5 6a2 2 0 0 1 2-2H10l2 3h7.5a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2zM3 10h18',
  upload: 'M12 16V3m-5 5 5-5 5 5M4 15v5h16v-5',
  user: 'M16 8a4 4 0 1 1-8 0 4 4 0 1 1 8 0ZM4 21v-2a6 6 0 0 1 6-6h4a6 6 0 0 1 6 6v2',
  reset: 'M3 11a9 9 0 1 1 2 7M3 4v7h7',
  arrow: 'M4 12h16m-6-6 6 6-6 6',
  tag: 'M3 3h9l10 10-9 9L3 12zM8 8h.1',
  layers: 'm3 7 9-4 9 4-9 4zM3 12l9 4 9-4M3 17l9 4 9-4',
  cast: 'M3 11V5h18v14h-6M3 15a6 6 0 0 1 6 6M3 11a10 10 0 0 1 10 10M3 20v1h1',
  port: 'M9 3 5 21M19 3l-4 18M3 9h19M2 15h19',
  db: 'M4 6a8 3 0 1 0 16 0 8 3 0 1 0-16 0M4 6v12c0 4 16 4 16 0V6M4 12c0 4 16 4 16 0'
}
</script>
<template>
  <svg v-if="paths[name]" viewBox="0 0 24 24" :width="size" :height="size" fill="none" stroke="currentColor"
    stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path :d="paths[name]"/></svg>
  <BaseIcon v-else :name="name" :size="size"/>
</template>
