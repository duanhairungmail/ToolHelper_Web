<script setup>
import { sizeText } from './packageModel.js'
defineProps({ task: { type: Object, required: true } })
</script>

<template>
  <dl class="result">
    <dt>软件版本</dt><dd>{{task.result.version}} · {{task.result.entries}} 项</dd>
    <dt>解压体积</dt><dd>外层 {{sizeText({size:task.result.expanded})}} · 数据库 {{sizeText({size:task.result.database})}}</dd>
    <dt>SHA-256</dt><dd>{{task.result.sha256}}</dd>
    <dt>匹配结果</dt><dd>{{task.match}} · 预览时核对主机授权</dd>
  </dl>
</template>

<style scoped>
.result { display:grid; grid-template-columns:76px minmax(0,1fr); gap:10px 15px; margin:0; font-size:13px; line-height:1.65 }
dt { color:var(--gray) }
dd { margin:0; overflow-wrap:anywhere }
</style>
