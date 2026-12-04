<script setup>
defineProps({ name: { type: String, required: true }, size: { type: [Number, String], default: 20 } })
const paths = {
  grid: ['M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z'],
  server: ['M4 3h16v7H4zM4 14h16v7H4z', 'M7 6.5h.01M7 17.5h.01M11 6.5h6M11 17.5h6'],
  shield: ['M12 3 4 6v6c0 5 8 9 8 9s8-4 8-9V6l-8-3Z', 'm8.5 12 2.5 2.5 4.5-5'],
  key: ['M15.5 3a5.5 5.5 0 0 0-5.2 7.3L3 17.5V21h4v-3h3v-3l3-2.3A5.5 5.5 0 1 0 15.5 3Z', 'M16.5 6.5h.01'],
  clock: ['M12 8v4l3 2', 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Z'],
  file: ['M14 2H5v20h14V7l-5-5Z', 'M14 2v5h5M8 12h8M8 16h6'],
  monitor: ['M3 4h18v13H3zM8 21h8M12 17v4'],
  database: ['M20 6c0 2-3.6 3-8 3S4 8 4 6s3.6-3 8-3 8 1 8 3Z', 'M4 6v12c0 2 3.6 3 8 3s8-1 8-3V6M4 12c0 2 3.6 3 8 3s8-1 8-3'],
  sliders: ['M4 6h5M13 6h7M4 12h10M18 12h2M4 18h2M10 18h10', 'M9 3v6M14 9v6M6 15v6'],
  terminal: ['m5 7 5 5-5 5M13 17h6'],
  chevron: ['m9 5 7 7-7 7'],
  down: ['m6 9 6 6 6-6'],
  arrow: ['M5 12h14m-5-5 5 5-5 5'],
  refresh: ['M20 7v5h-5M4 17v-5h5', 'M6 7a7 7 0 0 1 12-2l2 3M4 16l2 3a7 7 0 0 0 12-2'],
  scan: ['M8 3H3v5M16 3h5v5M21 16v5h-5M8 21H3v-5M7 12h10'],
  check: ['m5 12 4 4L19 6'],
  circleCheck: ['M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Z', 'm8 12 3 3 5-6'],
  info: ['M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0ZM12 11v6M12 7h.01'],
  warning: ['m12 3 10 18H2L12 3Z', 'M12 9v5M12 17h.01'],
  lock: ['M5 10h14v11H5zM8 10V7a4 4 0 0 1 8 0v3'],
  link: ['m10 13 4-4', 'M8 16l-1 1a4 4 0 0 1-6-6l4-4a4 4 0 0 1 6 0M16 8l1-1a4 4 0 0 1 6 6l-4 4a4 4 0 0 1-6 0'],
  plug: ['M8 3v5M16 3v5M6 8h12v3a6 6 0 0 1-12 0V8ZM12 17v4'],
  download: ['M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5'],
  upload: ['M12 16V3m-5 5 5-5 5 5M4 16v5h16v-5'],
  trash: ['M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7M14 10v7'],
  close: ['m6 6 12 12M6 18 18 6'],
  eye: ['M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12Z', 'M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z'],
  history: ['M3 4v5h5', 'M3 9a9 9 0 1 1 0 6M12 7v5l3 2'],
  search: ['M16 10a6 6 0 1 1-12 0 6 6 0 0 1 12 0Zm-1 5 6 6'],
  help: ['M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Z', 'M9 8a3 3 0 0 1 6 1c0 2-3 2-3 5M12 17h.01'],
  play: ['m9 5 11 7-11 7V5Z'],
  stop: ['M5 5h14v14H5z'],
  fingerprint: ['M5 10a7 7 0 0 1 14 0v3M8 17v-7a4 4 0 0 1 8 0v5a13 13 0 0 1-1 5M11 20c1-4 0-7 0-10a1 1 0 0 1 2 0M5 13v3M19 16l-1 4'],
  menu: ['M4 6h16M4 12h16M4 18h16'],
  expand: ['M8 3H3v5M16 3h5v5M21 16v5h-5M8 21H3v-5'],
  code: ['m8 7-5 5 5 5m8-10 5 5-5 5m-3-13-2 16']
}
</script>

<template>
  <svg :width="size" :height="size" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path v-for="(path, index) in paths[name] || paths.grid" :key="index" :d="path" /></svg>
</template>
