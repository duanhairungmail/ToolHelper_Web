<script setup>
defineProps({ database: Boolean })
</script>
<template>
  <svg class="art" viewBox="0 0 210 132" fill="none" aria-hidden="true">
    <defs>
      <linearGradient id="surface" x2="1" y2="1">
        <stop stop-color="#8ceaff"/><stop offset="1" stop-color="#5884ff"/>
      </linearGradient>
      <linearGradient id="edge">
        <stop stop-color="#3263cf"/><stop offset=".52" stop-color="#4b9dfd"/><stop offset="1" stop-color="#84deff"/>
      </linearGradient>
      <pattern id="dots" width="12" height="12" patternUnits="userSpaceOnUse">
        <circle cx="3" cy="3" r=".85" fill="#aedcff" opacity=".36"/>
      </pattern>
    </defs>
    <path fill="url(#dots)" d="M0 0h210v132H0z"/>
    <g stroke="#78c6ff" stroke-linejoin="round">
      <path opacity=".36" d="m56 87 65 34 65-34-65-34zM18 86l40 22h14l37 20M202 94l-41 22v10M200 19l-53 29M20 43l77 41"/>
      <path d="m36 70 38 20 44-23 28 16 24-13 20 10" opacity=".72"/>
      <g fill="#abf3ff"><circle cx="36" cy="70" r="2"/><circle cx="190" cy="80" r="2"/><circle cx="161" cy="126" r="2"/></g>
      <path d="m68 82 53 28 53-28v6l-53 28-53-28z" fill="#1a458d"/>
      <path d="m68 82 53 28 53-28-53-28z" fill="#2356a8"/>
      <g v-if="database">
        <g v-for="y in [74,54,34]" :key="y" :transform="'translate(121 ' + y + ')'">
          <path d="M-33 0v12c0 18 66 18 66 0V0" fill="url(#edge)"/>
          <ellipse rx="33" ry="13" fill="url(#surface)" stroke="#b5ecff"/>
          <path d="M-28 7v5M-23 10v5" stroke="#d6ffff" stroke-width="2"/>
        </g>
        <ellipse cx="121" cy="34" rx="21" ry="7" opacity=".65" stroke="#e0f6ff"/>
      </g>
      <g v-else>
        <path d="m84 32 8-4 71 20v45l-8 4-71-20z" fill="url(#surface)"/>
        <path d="m84 32 71 20v45L84 77z" fill="#174286" stroke="#b2e6ff"/>
        <path d="m89 38 61 17v35L89 73z" fill="#142e63"/>
        <path d="m103 51 9 10-9 5m14 4 13 4" stroke="#95f3ee" stroke-width="3" stroke-linecap="round"/>
        <path d="m85 77-16 8 70 21 16-9z" fill="url(#surface)"/>
        <path d="m69 85 70 21 16-9v3l-16 9-70-21z" fill="url(#edge)"/>
      </g>
      <path stroke="#98ebff" stroke-width="1.5" d="M65 22v10m-5-5h10m102 2v10m-5-5h10"/>
    </g>
  </svg>
</template>
