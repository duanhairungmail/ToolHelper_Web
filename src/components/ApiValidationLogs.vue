<script setup>
defineProps({ items: { type: Array, required: true } })
</script>
<template>
  <ul v-if="items.length">
    <li v-for="(entry, index) in items" :key="index" class="line">
      <time>{{ entry.slice(1, 9) }}</time><span>{{ entry.slice(11) }}</span>
    </li>
  </ul>
  <p v-else class="subdued">暂无运行日志</p>
</template>

<style scoped>
ul {padding:0;list-style:none;margin:12px 0 0}
li {display:flex;gap:12px;padding:7px 0;font-size:13px;align-items:baseline;overflow-wrap:anywhere}
time {font:12px/1.55 Consolas,monospace;flex:none}
time,.subdued {color:var(--sub)}
</style>
