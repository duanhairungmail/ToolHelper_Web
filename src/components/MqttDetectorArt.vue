<script setup>
defineProps({ state: String })
</script>

<template>
  <svg viewBox="0 0 160 116" fill="none" aria-hidden="true" :class="state">
    <defs>
      <linearGradient id="face" x1="0" y1="0" x2=".85" y2="1">
        <stop stop-color="#fff"/><stop offset="1" stop-color="#e2edfc"/>
      </linearGradient>
      <linearGradient id="pipe">
        <stop stop-color="#b7cbe8"/><stop offset=".4" stop-color="white"/><stop offset="1" stop-color="#a4bfdf"/>
      </linearGradient>
      <pattern id="dots" width="8" height="8" patternUnits="userSpaceOnUse">
        <circle cx="2" cy="2" r=".8" fill="#b6ccf8"/>
      </pattern>
    </defs>
    <rect width="160" height="116" fill="url(#dots)" opacity=".65"/>
    <ellipse cx="80" cy="103" rx="59" ry="6" fill="#d2e1fa" opacity=".7"/>
    <g stroke="#839fc8" stroke-width="1.1" stroke-linejoin="round">
      <g v-for="x in [39,61,83,105]" :key="x" :transform="'translate('+x+' 6)'">
        <rect x="1" y="2" width="10" height="19" fill="url(#pipe)"/>
        <ellipse cx="6" cy="2" rx="5" ry="1.6" fill="#758fad"/>
        <rect y="14" width="12" height="8" fill="url(#pipe)" rx="1"/>
      </g>
      <path d="M22 31 31 24H132L139 29V92L130 101H22Z" fill="#c6d8f2"/>
      <path d="M22 31 31 24H132L139 29 130 35H22Z" fill="#fcfdff"/>
      <rect x="20" y="31" width="111" height="70" rx="5" fill="url(#face)"/>
      <rect x="25" y="36" width="101" height="60" rx="3" stroke="#c1d4ef"/>
      <rect x="33" y="45" width="58" height="40" rx="3" fill="#233d68" stroke="#57749f"/>
      <rect x="39" y="51" width="46" height="19" rx="1" fill="#d9ecff"/>
      <path d="M41 62H49L52 56 56 65 59 60H68L72 55 75 63H83" stroke="#2c69dc" stroke-width="1.6"/>
      <path d="M40 77H48M54 77H62M68 77H76" stroke="#acc3e6" stroke-width="3"/>
      <path v-for="y in [67,71,75,79,83]" :key="y" :d="'M100 '+y+'h17'" stroke-linecap="round"/>
      <circle cx="108.5" cy="52" r="6.5" fill="white"/>
      <circle cx="108.5" cy="52" r="4" fill="currentColor" stroke="none"/>
      <path d="M134 45V85" stroke="#a3bcdc"/>
    </g>
  </svg>
</template>
