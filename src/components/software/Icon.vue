<script setup>
import BaseIcon from '../KylinIcon.vue'
defineProps({ name: String, size: {type: Number,default:18} })
const paths = {
  box:'M21 7 12 2 3 7v10l9 5 9-5z M3 7l9 5 9-5M12 12v10M7.5 4.5l9 5v4',
  remove:'M20 10V7L12 2 3 7v10l8 4.5M3 7l9 5 8-5M12 12v5M7.5 4.5l9 5M15 18h7',
  folder:'M3 18V5h7l2 3h9v3H6l-3 8h16l3-8h-3',
  verify:'M9 5H5v16h14V5h-4M9 3h6v4H9zM8 14l3 3 5-6',
  reset:'M3 4v6h6M4 9a9 9 0 1 1 0 7',
  swap:'M3 8h17l-4-4M21 16H4l4 4',
  lab:'M9 3h6M10 3v6L4 19q-1 2 2 2h12q3 0 2-2L14 9V3M8 13h8',
  usb:'M4 8h16v12H4z M8 8V3h8v5M8 16h8',
  script:'M5 3h11l4 4v14H5zM15 3v5h5M8 11l3 3-3 3M13 17h3',
  list:'M4 6h2M10 6h10M4 12h2M10 12h10M4 18h2M10 18h10',
  copy:'M8 8h12v13H8zM16 5V3H4v13h1',
  power:'M12 3v9M6 6a9 9 0 1 0 12 0',
  up:'m6 15 6-6 6 6',
  chip:'M5 5h14v14H5zM9 9h6v6H9zM9 2v3M15 2v3M9 19v3M15 19v3M2 9h3M2 15h3M19 9h3M19 15h3',
  screen:'M3 4h18v13H3zM8 21h8M12 17v4M7 8l3 2-3 2M13 12h3'
}
</script>
<template>
  <svg v-if="paths[name]" :width="size" :height="size" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path :d="paths[name]"/></svg>
  <BaseIcon v-else :name="name" :size="size"/>
</template>
