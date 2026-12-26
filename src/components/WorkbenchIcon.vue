<script setup>
import BaseIcon from './ApiValidationIcon.vue'
defineProps({ name: String, size: { type: Number, default: 18 }, filled: Boolean })
const paths = {
  uninstall: 'M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7m4-7v7',
  package: 'M21 7 12 2 3 7v10l9 5 9-5z M3 7l9 5 9-5M12 12v10M7.5 4.5l9 5v4',
  star: 'm12 2 3.15 6.45 7.1 1.03-5.13 5 1.22 7.06L12 18.2l-6.34 3.34 1.21-7.06-5.12-5 7.1-1.03Z',
  home: 'M3 10 12 3l9 7v10a1 1 0 0 1-1 1h-5v-7H9v7H4a1 1 0 0 1-1-1z',
  history: 'M3 11a9 9 0 1 1 2 7M3 4v7h6m3-4v5l3 2',
  info: 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0ZM12 11v5m0-9v.25',
  keyboard: 'M2 6Q2 5 3 5H21Q22 5 22 6V18Q22 19 21 19H3Q2 19 2 18ZM6 9h.1m3.9 0h.1m3.9 0h.1m3.9 0h.1M6 12h.1m3.9 0h.1m3.9 0h.1m3.9 0h.1M8 15.5h8',
  sql: 'M14 2H6a2 2 0 0 0-2 2v16q0 2 2 2h12q2 0 2-2V8zm0 0v6h6M10 12l-3 3 3 3m4-6 3 3-3 3',
  remote: 'M4 4h16q1 0 1 1v11q0 1-1 1H4q-1 0-1-1V5q0-1 1-1M8 21h8m-4 0v-4M7 8l2.5 2.5L7 13m5 0h4',
  menu: 'M3 6h18M3 12h18M3 18h18',
  chip: 'M5 5h14v14H5zM9 9h6v6H9zM9 2v3m6-3v3M9 19v3m6-3v3M2 9h3m-3 6h3m14-6h3m-3 6h3',
  serial: 'M3 6h18l-2 11H5zM7 10h.1m3.2 0h.1m3.2 0h.1m3.2 0h.1M9 13.5h.1m3 0h.1m3 0h.1',
  meter: 'M3 18a10 10 0 1 1 18 0zM12 14l5-6M6 11l1 1m5-6v1'
}
</script>
<template>
  <svg v-if="paths[name]" viewBox="0 0 24 24" :width="size" :height="size" :fill="filled ? 'currentColor' : 'none'"
    stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path :d="paths[name]"/>
  </svg>
  <BaseIcon v-else :name="name" :size="size"/>
</template>
