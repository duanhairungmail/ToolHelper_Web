<script setup>
defineProps({ name: { type: String, required: true }, size: { type: [Number, String], default: 20 } })
const paths = {
  save: ['M4 3h12l5 5v13H3V3h1ZM8 3v6h8V3M7 21v-8h10v8'],
  plus: ['M5 12h14M12 5v14'],
  edit: ['M4 16 17 3l4 4L8 20l-5 1zM14 6l4 4'],
  check: ['m5 12 5 5 9-10'],
  panelClose: ['M3 4h18v16H3zM9 4v16m7-12-4 4 4 4'],
  panelOpen: ['M3 4h18v16H3zM9 4v16m4-12 4 4-4 4'],
  network: ['M9 3h6v5H9zM3 16h6v5H3zM15 16h6v5h-6zM12 8v4M6 16v-4h12v4'],
  flow: ['M3 9h6v6H3zM15 2h6v6h-6zM15 16h6v6h-6zM9 12h3V5h3M12 12v7h3'],
  grid: ['M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z'],
  server: ['M4 3h16v7H4zM4 14h16v7H4z', 'M7 6.5h.01M7 17.5h.01M11 6.5h6M11 17.5h6'],
  shield: ['M12 3 4 6v6c0 5 8 9 8 9s8-4 8-9V6l-8-3Z', 'm8.5 12 2.5 2.5 4.5-5'],
  clock: ['M12 8v4l3 2', 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Z'],
  monitor: ['M3 4h18v13H3zM8 21h8M12 17v4'],
  database: ['M20 6c0 2-3.6 3-8 3S4 8 4 6s3.6-3 8-3 8 1 8 3Z', 'M4 6v12c0 2 3.6 3 8 3s8-1 8-3V6M4 12c0 2 3.6 3 8 3s8-1 8-3'],
  sliders: ['M4 6h5M13 6h7M4 12h10M18 12h2M4 18h2M10 18h10', 'M9 3v6M14 9v6M6 15v6'],
  terminal: ['m5 7 5 5-5 5M13 17h6'],
  chevron: ['m9 5 7 7-7 7'],
  down: ['m6 9 6 6 6-6'],
  scan: ['M8 3H3v5M16 3h5v5M21 16v5h-5M8 21H3v-5M7 12h10'],
  lock: ['M5 10h14v11H5zM8 10V7a4 4 0 0 1 8 0v3'],
  link: ['m10 13 4-4', 'M8 16l-1 1a4 4 0 0 1-6-6l4-4a4 4 0 0 1 6 0M16 8l1-1a4 4 0 0 1 6 6l-4 4a4 4 0 0 1-6 0'],
  plug: ['M8 3v5M16 3v5M6 8h12v3a6 6 0 0 1-12 0V8ZM12 17v4'],
  close: ['m6 6 12 12M6 18 18 6'],
  code: ['m8 7-5 5 5 5m8-10 5 5-5 5m-3-13-2 16']
}
</script>

<template>
  <svg :width="size" :height="size" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path v-for="(path, index) in paths[name] || paths.grid" :key="index" :d="path" /></svg>
</template>
