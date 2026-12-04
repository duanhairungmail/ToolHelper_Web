<script setup>
import NavigationIcon from './NavigationIcon.vue'
defineProps({ name: { type: String, required: true }, size: { type: [Number, String], default: 18 } })
const extra = {
  arrow: 'M5 12h14m-5-5 5 5-5 5', check: 'm5 12 4 4L19 6',
  download: 'M12 3v12m-4-4 4 4 4-4M4 16v5h16v-5', refresh: 'M20 7v5h-5M4 17v-5h5M5 8a8 8 0 0 1 13-3l2 3M4 16l2 3a8 8 0 0 0 13-3',
  alert: 'M12 3 2 21h20L12 3Zm0 6v5m0 3v.01', info: 'M12 11v6m0-10v.01M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0',
  trash: 'M3 6h18M9 6V3h6v3M6 6l1 15h10l1-15M10 10v7m4-7v7', stop: 'M6 6h12v12H6z', plus: 'M12 5v14M5 12h14'
}
</script>
<template><svg v-if="extra[name]" :width="size" :height="size" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path :d="extra[name]" /></svg><NavigationIcon v-else :name="name" :size="size" /></template>
