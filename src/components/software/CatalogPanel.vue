<script setup>
import { ref } from 'vue'
import { compareCatalog, shortDigest } from './packageModel.js'
import Icon from './Icon.vue'

const props=defineProps({ catalog:Object, pkg:Object, report:Object })
const comparison=ref(null), error=ref(''), reading=ref(false)
async function preview(event) {
  const file=event.target.files[0]
  event.target.value=''
  if (!file) return
  reading.value=true
  comparison.value=null
  error.value=''
  try {
    if (file.size>262144) throw new Error('参考清单不能超过 256 KiB。')
    comparison.value=compareCatalog(props.catalog, JSON.parse(await file.text()))
  } catch (e) {
    error.value=e instanceof SyntaxError ? '无法解析 JSON，请核对清单文件。' : e.message
  } finally { reading.value=false }
}
</script>
<template>
  <div class="catalog-head">
    <strong>当前清单 R{{catalog.revision}} · 已登记 {{catalog.entries.length}} 个安装包</strong>
    <label class="control"><Icon name="folder" :size="16"/>对比 JSON<input type="file" accept=".json" :disabled="reading" @change="preview"/></label>
  </div>
  <div class="catalog-list"><details v-for="entry in catalog.entries" :key="entry.sha256">
    <summary>{{entry.version}} · {{shortDigest(entry.sha256)}}</summary>
    <dl><dt>安装包</dt><dd>{{entry.sha256}}</dd><dt>install.sh</dt><dd>{{entry.install}}</dd><dt>uninstall.sh</dt><dd>{{entry.uninstall}}</dd></dl>
  </details></div>
  <p v-if="pkg">当前安装包 {{pkg.name}} · {{pkg.verdict.status}}</p>
  <p v-if="report?.facts.directory==='present'">已装版本 {{report.facts.version||'未知'}} · {{report.items['安装回执']}}</p>
  <p v-if="error" class="alert" role="alert">{{error}}</p>
  <template v-if="comparison">
    <strong>变更预览　R{{catalog.revision}} → R{{comparison.revision}}</strong>
    <div v-if="comparison.changes.length" class="catalog-list">
      <p v-for="{entry,label} in comparison.changes" :key="entry.sha256">
        <span :class="label==='新增'?'green':'red'">{{label}}</span> {{entry.version}} · {{shortDigest(entry.sha256)}}
        <strong v-if="pkg?.sha256===entry.sha256"> · 当前安装包</strong>
        <strong v-if="report?.facts.receipt===entry.sha256"> · 已安装版本</strong>
      </p>
    </div>
    <p v-else>登记内容没有变化。</p>
  </template>
  <div class="hint">JSON 仅在浏览器本地对比。生效清单由本机 Java 服务加载，执行前另行核对主机授权与脚本摘要。</div>
</template>
<style scoped src="./workbench.css"></style>
<style scoped>
.catalog-head{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:8px}
.catalog-head label{position:relative}
.catalog-head input{position:absolute;inset:0;opacity:0;width:100%;cursor:pointer}
.catalog-head label:focus-within{outline:2px solid var(--blue)}
</style>
