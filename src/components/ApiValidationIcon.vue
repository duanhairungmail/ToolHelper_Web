<script setup>
import NavigationIcon from './NavigationIcon.vue'

defineProps({ name: { type: String, required: true }, size: { type: Number, default: 16 } })
const paths = {
  skipped: 'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0ZM8 12h8',
  play: 'M6 4.8Q6 3 7.6 4L20 11q1.6 1 0 2L7.6 20Q6 21 6 19.2Z',
  stop: 'M5 5h14v14H5z',
  search: 'M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0ZM15 15l6 6',
  ok: 'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0Zm-14 0 3 3 5-6',
  http: 'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0ZM12 11v5m0-9v.2',
  fail: 'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0ZM12 7v6m0 4v-.2',
  pulse: 'M2 12h5l3-9 4 18 3-9h5',
  export: 'M12 3v12m-5-5 5 5 5-5M4 15v5h16v-5',
  list: 'M9 5h12M9 12h12M9 19h12M3 5h.5M3 12h.5M3 19h.5',
  clear: 'M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7m4-7v7',
  expand: 'M4 9V4h5m6 0h5v5M4 15v5h5m6 0h5v-5',
  copy: 'M9 9h12v12H9zM15 6V3H3v12h3',
  refresh: 'M20 10a8.2 8.2 0 1 0-.5 6M20 4v6h-6',
}
</script>

<template>
  <svg v-if="paths[name]" :width="size" :height="size" viewBox="0 0 24 24" :fill="['play','stop'].includes(name) ? 'currentColor' : 'none'"
    stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path :d="paths[name]"/>
  </svg>
  <NavigationIcon v-else :name="name" :size="size" />
</template>
