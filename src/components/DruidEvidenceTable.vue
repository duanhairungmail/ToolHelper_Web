<script setup>
import { computed, ref, watch } from 'vue'
import Icon from './WorkbenchIcon.vue'
import { druidLabel as label } from '../composables/useDruidScan.js'
import { druidRuleName, druidState, druidStates } from '../utils/druidPresentation.js'

const props = defineProps({ evidence: { type: Array, required: true } })
const filters = { all: '全部端点', exposed: '可访问', unknown: '无法判断', blocked: '已拦截' }
const outcomes = { DATA_EXPOSED: '数据匿名暴露', PAGE_EXPOSED: '页面匿名暴露', PATH_NOT_FOUND: '路径未发现' }
const advice = {
  exposed: '限制监控入口访问，并分别复查页面和数据接口。',
  unknown: '核实响应来源和路径后再复核，暂不能认定已修复。',
  blocked: '本次拦截只代表当前来源和路径，不能证明其他来源也被拦截。'
}
const filter = ref('all')
const search = ref('')
const expanded = ref(null)
// 只对已脱敏的结果排序；HTTP 状态码不参与复测结论的判定。
const priority = item => {
  if (item.retest?.status === 'DATA_EXPOSED') return 0
  return { exposed: 1, unknown: 2, blocked: 3 }[druidState(item.retest)]
}
const visible = computed(() => {
  const query = search.value.trim().toLowerCase()
  return props.evidence.filter(item =>
    (filter.value === 'all' || druidState(item.retest) === filter.value) &&
    (druidRuleName(item) + item.path).toLowerCase().includes(query)
  ).sort((a, b) => priority(a) - priority(b))
})
watch(visible, list => { expanded.value = list[0] || null }, { immediate: true })
function toggle(item) {
  expanded.value = expanded.value === item ? null : item
}
</script>

<template>
  <div class="ops-tabs">
    <button v-for="(name, key) in filters" :key="key" :aria-pressed="filter === key" @click="filter = key">{{ name }}</button>
    <label class="query"><Icon name="search" :size="16" /><input v-model="search" type="search" aria-label="搜索端点" placeholder="搜索名称或路径" /></label>
  </div>
  <div class="evidence-scroll" :key="filter">
    <table v-if="visible.length">
      <thead><tr><th>端点名称</th><th class="path">路径</th><th>HTTP</th><th>复测结论</th><th></th></tr></thead>
      <tbody v-for="item in visible" :key="item.ruleId">
        <tr :class="{ current: expanded === item }" @click="toggle(item)">
          <td>
            <button class="row-name" :aria-expanded="expanded === item" @click.stop="toggle(item)">{{ druidRuleName(item) }}</button>
            <code class="compact-path">{{ item.path }}</code>
          </td>
          <td class="path"><code>{{ item.path }}</code></td>
          <td><code>{{ item.httpStatus || '—' }}</code></td>
          <td><span class="status-badge" :class="druidStates[druidState(item.retest)].tone">
            <i></i>{{ outcomes[item.retest?.status] || druidStates[druidState(item.retest)].label }}
          </span></td>
          <td><Icon :name="expanded === item ? 'down' : 'chevron'" :size="15" /></td>
        </tr>
        <tr v-if="expanded === item" class="evidence">
          <td colspan="5">
            <strong>判定依据</strong> {{ item.retest?.conclusion || '缺少复测结论' }}
            <p>{{ item.message }}</p>
            <p><strong>复核建议</strong> {{ advice[druidState(item.retest)] }}</p>
            <small>{{ item.method }} · {{ label(item.status) }} · 风险 {{ label(item.severity) }} · 样本 {{ item.sampleCount ?? '—' }} · {{ item.fields?.join(' / ') || '无数据字段' }}</small>
          </td>
        </tr>
      </tbody>
    </table>
    <p v-else class="ops-empty">没有符合条件的端点</p>
  </div>
  <footer>显示 {{ visible.length }} / {{ evidence.length }} 个端点 <span>按复核优先级排列 · 已脱敏</span></footer>
</template>

<style scoped src="../assets/styles/security-ops.css"></style>
<style scoped>
.query { margin-left:auto; display:flex; align-items:center; gap:7px; padding:0 10px; border:1px solid #d5deeb; border-radius:8px; color:var(--muted); max-width:100% }
.query:focus-within { border-color:var(--accent) }
.query input { outline:none; min-width:0; width:175px; height:34px; border:none; color:#182842 }
.evidence-scroll { max-height:clamp(370px,100dvh - 350px,840px); overflow:auto; scrollbar-width:thin }
table { font-size:13px; color:#435773; border-collapse:separate; border-spacing:0 }
th,td { padding:12px 8px; border-bottom:1px solid #ebeff6; overflow-wrap:anywhere }
th { padding-block:9px; color:var(--muted); background:#f5f8fc; font-size:12px; font-weight:500; position:sticky; top:0 }
th:first-child,td:first-child { padding-left:var(--pad) }
td:last-child:not(:only-child) { width:36px; color:#8291a9 }
tbody tr:first-child { cursor:pointer }
tbody tr:first-child:hover { background:#f6f9ff }
.row-name { border:none; background:transparent; color:#182842; padding:0; font-weight:600; text-align:left }
.compact-path { display:none }
.current,.evidence { background:#f3f7ff }
.current td:first-child,.evidence td { box-shadow:inset 3px 0 var(--accent) }
.current .row-name { color:var(--accent) }
.evidence td { padding-right:var(--pad); line-height:1.7 }
.evidence strong { margin-right:6px }
.evidence p { margin:4px 0 }
.evidence small { display:block; color:var(--muted); margin-top:8px; font-size:12px }
footer { display:flex; gap:8px; justify-content:space-between; flex-wrap:wrap; font-size:12px; padding:12px var(--pad); color:var(--muted) }
@container security (max-width:830px) {
  .query { order:-1; width:100%; margin-top:10px }
  .query input { flex:1 }
}
@container security (max-width:570px) or ((min-width:636px) and (max-width:760px)) {
  .path { display:none }
  .compact-path { display:block; font-size:11px; color:var(--muted) }
  th,td { padding:9px 4px; font-size:12px }
  td:last-child:not(:only-child) { width:21px }
}
</style>
