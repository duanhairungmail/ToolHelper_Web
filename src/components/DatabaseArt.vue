<script setup>
defineProps({ type: String })
</script>

<template>
  <svg class="engine" viewBox="0 0 250 126" fill="none" stroke="currentColor" aria-hidden="true">
    <path opacity=".36" d="m12 66 113 56 113-56M12 50l113 56 113-56M34 98l179-88M34 10l179 88" stroke-dasharray="3 5"/>
    <path d="m125 45 69 34-69 34-69-34z" fill="currentColor" fill-opacity=".09" stroke-opacity=".5"/>
    <path d="M16 80h29l42-21m76 6 30-15h39M56 18l46 23M150 92l34 17h32" stroke-opacity=".5"/>
    <g fill="currentColor"><circle cx="16" cy="80" r="2"/><circle cx="232" cy="50" r="2"/><circle cx="216" cy="109" r="2"/></g>
    <g v-for="n in [2,1,0]" :key="n" :transform="'translate(125 ' + (31 + n*19) + ')'" stroke-width="1.5">
      <template v-if="type==='MySQL'">
        <path d="M-37 0v13c0 21 74 21 74 0V0" fill="white"/>
        <path d="M-37 0v13c0 21 74 21 74 0V0" fill="currentColor" fill-opacity=".15"/>
        <ellipse rx="37" ry="15" fill="white"/>
        <ellipse rx="27" ry="9" fill="currentColor" fill-opacity=".09" stroke-opacity=".52"/>
        <path d="M-29 11v5m5-3v5"/>
      </template>
      <template v-else>
        <path d="M-43 0v9l43 21L43 9V0" fill="white"/>
        <path d="M-43 0v9l43 21L43 9V0" fill="currentColor" fill-opacity=".17"/>
        <path d="m0-21 43 21L0 21-43 0z" fill="white"/>
        <path d="m0-15 30 15L0 15-30 0z" fill="currentColor" fill-opacity=".12" stroke-opacity=".5"/>
        <path d="M-34 8v4m5-1v4"/>
      </template>
    </g>
  </svg>
</template>
