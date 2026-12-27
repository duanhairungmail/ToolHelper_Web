<script setup>
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import Icon from './ApiValidationIcon.vue'
import DetailInfo from './ApiValidationDetail.vue'
import LogList from './ApiValidationLogs.vue'
import StationParameters from './StationParameters.vue'
import { useLogDrawer } from '@/composables/useLogDrawer'
import { useApiValidation } from '@/composables/useApiValidation'
import { operations, validationSummary } from '@/utils/apiValidationResults'

const { lines, append, clear } = useLogDrawer()
const { snapshot, endpoints, error, pending, available, tab, dialog, selectedIds, cron, nextRun, form, connected, running, busy, canRun,
  refresh, login, logout, openSelection, submitSelection, query, stop, cancel, preview, clearLogs, download } = useApiValidation({ append, clear })

const tabs = {
  results: { label: '验证结果', icon: 'list', placeholder: '搜索接口名称、路径或状态码' },
  devices: { label: '设备 ID', icon: 'server', placeholder: '搜索设备名称、地址或 ID',
    fields: { name: '设备名称', address: '通信地址', id: '设备 ID' } },
  topics: { label: 'MQTT 主题', icon: 'flow', placeholder: '搜索网关或主题',
    fields: { gateName: '网关名称', downTopic: '下行主题（订阅）', upTopic: '上行主题（发布）' } },
  station: { label: '站点信息管理', icon: 'grid', stationTab: true },
  gateways: { label: '网关管理', icon: 'flow', stationTab: true },
  equipment: { label: '设备管理', icon: 'server', stationTab: true },
  io: { label: '报警信号与I/O', icon: 'pulse', stationTab: true },
  settings: { label: '系统设置', icon: 'grid', stationTab: true }
}
const stationPanel = ref(null)
const isStationTab = computed(() => tabs[tab.value].stationTab === true)
function selectTab(key) {
  if (key !== tab.value && (!isStationTab.value || stationPanel.value?.discardDraft())) tab.value = key
}
const titles = { connect: '连接设置', verify: '选择验证接口', auto: '自动检测', export: '导出当前表格', logs: '运行日志', detail: '接口详情' }
const readOnly = computed(() => endpoints.value.filter(item => !item.sideEffect))
const writes = computed(() => endpoints.value.filter(item => item.sideEffect))
const writeCount = computed(() => writes.value.filter(item => selectedIds.value.includes(item.id)).length)
const job = computed(() => snapshot.value?.currentTask)
const auto = computed(() => snapshot.value?.auto)
const format = ref('xlsx'), modal = ref(null), feedback = ref('')
const inspector = ref(null), tableBox = ref(null), selected = ref(null)
const search = ref(''), filter = ref('all'), page = ref(1)
const pageSize = 50
const summary = computed(() => validationSummary(snapshot.value?.results))
const groups = computed(() => ({
  all: '全部接口', ok: '业务成功', http: '仅 HTTP 成功', fail: '异常',
  ...(summary.value.counts.skipped ? { skipped: '未执行' } : {})
}))
const current = computed(() => tab.value === 'results' ? summary.value.rows : snapshot.value?.[tab.value] || [])
const canExport = computed(() => available.value && snapshot.value?.connectionId && !busy.value && current.value.length > 0)
const logs = computed(() => [...lines.value].reverse())
const filtered = computed(() => {
  const keyword = search.value.trim().toLowerCase()
  const results = tab.value === 'results'
  if (!keyword && (!results || filter.value === 'all')) return current.value
  return current.value.filter(row => {
    if (results && filter.value !== 'all' && filter.value !== row.state) return false
    if (!keyword) return true
    const fields = results ? [row.name, row.path, row.method, row.httpStatus, row.label] : Object.values(row)
    return fields.some(value => String(value ?? '').toLowerCase().includes(keyword))
  })
})
const pages = computed(() => Math.max(1, Math.ceil(filtered.value.length / pageSize)))
const visible = computed(() => filtered.value.slice((page.value - 1) * pageSize, page.value * pageSize))
// 只记住接口 ID，每次轮询用最新快照解析详情，避免展示旧响应。
const detail = computed(() => {
  if (tab.value !== 'results') return null
  const rows = visible.value
  return rows.find(item => item.endpointId === selected.value) ?? rows.find(item => item.state === 'fail') ?? rows[0]
})
function resetFilters() {
  search.value = ''
  filter.value = 'all'
  page.value = 1
}
watch(tab, resetFilters, { flush: 'sync' })
watch([search, filter], () => { page.value = 1 })
watch(pages, total => { page.value = Math.min(page.value, total) })
watch([tab, page, search, filter], () => { if (tableBox.value) tableBox.value.scrollTop = 0 })
watch(groups, values => { if (!values[filter.value]) filter.value = 'all' })
watch(() => job.value?.taskId, () => {
  if (job.value?.operation === 'VERIFY') selected.value = null
})
watch([() => snapshot.value?.connectionId, connected], () => {
  resetFilters()
  selected.value = null
  form.allowInsecureHttp = false
  form.password = ''
  if (dialog.value !== 'connect' || connected.value) dialog.value = ''
})
watch(() => form.scheme, () => { form.allowInsecureHttp = false })
watch(cron, () => { nextRun.value = '' })
watch(dialog, view => {
  feedback.value = ''
  if (view) modal.value.showModal()
  else {
    form.password = ''
    form.allowInsecureHttp = false
    modal.value.close()
  }
}, { flush: 'post' })
function close() { dialog.value = '' }
function inspect(item) {
  selected.value = item.endpointId
  if (!inspector.value?.offsetWidth) dialog.value = 'detail'
}
async function locate(item) {
  tab.value = 'results'
  resetFilters()
  await nextTick()
  inspect(item)
  if (!dialog.value) document.getElementById('api-row-' + item.endpointId)?.scrollIntoView({ block: 'nearest' })
}
function runSelection() {
  submitSelection()
  if (!dialog.value) resetFilters()
}
function exportTable() {
  close()
  download(format.value)
}
let feedbackTimer
function notify(message) {
  feedback.value = message
  clearTimeout(feedbackTimer)
  feedbackTimer = setTimeout(() => { feedback.value = '' }, 2600)
}
async function copy(value) {
  try { await navigator.clipboard.writeText(value); notify('已复制') }
  catch { notify('浏览器未允许复制，请手动选取文本') }
}
onUnmounted(() => clearTimeout(feedbackTimer))
</script>

<template>
  <div class="api-workbench">
    <header class="title line" data-od-id="page-header">
      <h1>极早期接口验证</h1>
      <button class="target" :disabled="busy || !available" @click="dialog='connect'">
        <i class="dot" :class="{ online: available && connected }"></i>
        {{ !available ? (error ? '本机服务不可用' : '正在连接') : connected ? '已连接' : '未登录' }}
        <code v-if="snapshot?.target" :title="snapshot.target">{{ snapshot.target }}</code><Icon name="down" :size="14"/>
      </button>
      <button class="icon" aria-label="刷新状态" title="刷新状态" :disabled="pending" @click="refresh"><Icon name="refresh"/></button>
      <div class="actions line push">
        <button v-if="auto?.running" class="danger" :disabled="pending || !available" @click="stop"><Icon name="stop"/>停止检测</button>
        <button v-else-if="snapshot?.busy" :disabled="pending || !available" @click="cancel"><Icon name="stop"/>取消任务</button>
        <template v-else-if="connected">
          <button :disabled="!canRun" @click="openSelection('auto')"><Icon name="clock"/>自动检测</button>
          <button class="primary" :disabled="!canRun" @click="openSelection('verify')"><Icon name="play" :size="14"/>开始验证</button>
        </template>
        <button v-else class="primary" :disabled="!available || busy" @click="dialog='connect'"><Icon name="link"/>登录目标</button>
      </div>
    </header>
    <div v-if="error && !dialog" class="notice" role="alert">{{ error.message }} · {{ error.code }} <small v-if="error.requestId">请求标识 {{ error.requestId }}</small></div>
    <div v-if="job?.status === 'FAILED'" class="notice" role="alert">
      {{ job.message }} · {{ job.errorCode }}
      <span v-if="job.operation !== 'VERIFY'">本次未更新表格。</span>
    </div>
    <div v-if="snapshot?.busy && job" class="running line" role="status">
      <Icon name="pulse"/>正在{{ operations[job.operation] }}
      <progress v-if="job.total" :value="job.done" :max="job.total"/>
      已完成 {{ job.done }} <span v-if="job.total">/ {{ job.total }}</span><span v-if="job.page">第 {{ job.page }} 页</span>
    </div>
    <div v-if="auto?.running || auto?.cron" class="running line" role="status">
      <Icon name="clock"/>{{ auto.running ? '自动检测中' : '自动检测已停止' }} · 已启动 {{ auto.cycles }} 轮
      <span v-if="auto.successRate != null" title="包含仅 HTTP 成功的接口">最近 10 轮通过率 {{ auto.successRate.toFixed(1) }}%</span>
      <span v-if="auto.nextRun">下次 {{ auto.nextRun }}（{{ auto.zone }}）</span>
      <span v-if="auto.stopReason">{{ auto.stopReason }}</span>
    </div>
    <section class="summary sheet">
      <div class="overview">
        <div class="line"><h2>本轮验证</h2>
          <span class="subdued">{{ job?.operation === 'VERIFY' && job.status === 'CANCELLED' ? '已取消' : !summary.rows.length && !running ? '暂无结果' : '' }}</span>
        </div>
        <div class="stats">
          <button v-for="(title, key) in groups" :key="key" :class="['stat', key]"
            :aria-pressed="tab === 'results' && filter === key" @click="tab='results'; filter=key; search=''">
            <span class="line"><Icon :name="key === 'all' ? 'grid' : key" :size="15"/>{{ title }}</span>
            <b>{{ summary.counts[key] }}</b>
          </button>
        </div>
      </div>
      <div class="latency">
        <div class="line"><h2>接口耗时</h2><span class="subdued push">平均 <b>{{ summary.average ?? '—' }}</b> ms</span></div>
        <div class="bars" v-if="summary.rows.length">
          <button v-for="item in summary.rows" :key="item.endpointId" :class="[item.state, {current: detail?.endpointId === item.endpointId}]"
            :title="item.name + ' · ' + item.duration" :aria-label="item.name + ' ' + item.duration" @click="locate(item)">
            <span v-if="item.state !== 'skipped'" :style="{height: item.elapsedMs / (summary.peak || 1) * 100 + '%'}"></span>
            <small>{{ item.index }}</small>
          </button>
        </div>
        <p v-else class="subdued">验证后显示各接口耗时</p>
      </div>
    </section>
    <div class="content-grid">
      <section class="results sheet">
        <div class="tabbar line">
          <button v-for="(item,key) in tabs" :key="key" :aria-pressed="tab === key" @click="selectTab(key)">
            <Icon :name="item.icon"/>{{ item.label }}<small v-if="!item.stationTab">{{ snapshot?.[key]?.length || 0 }}</small>
          </button>
          <button v-if="!isStationTab" class="export push" :disabled="!canExport" @click="dialog='export'"><Icon name="export"/>导出</button>
        </div>
        <StationParameters v-if="isStationTab" :key="snapshot?.connectionId" ref="stationPanel" :active="tab" :connection-id="connected ? snapshot?.connectionId : null" :target="snapshot?.target" :busy="busy || !available" @login="dialog='connect'"/>
        <template v-if="!isStationTab">
        <div class="tools line">
          <label class="search"><Icon name="search"/><input v-model="search" type="search" aria-label="搜索当前表格" :placeholder="tabs[tab].placeholder"></label>
          <select v-if="tab === 'results'" v-model="filter" aria-label="筛选结果">
            <option v-for="(value,key) in groups" :key="key" :value="key">{{ key === 'all' ? '全部状态' : value }}</option>
          </select>
          <button v-else :disabled="!canRun" @click="resetFilters(); query(tab === 'topics')"><Icon name="refresh"/>{{ tab === 'devices' ? '获取设备 ID' : '获取 MQTT 主题' }}</button>
        </div>
        <div class="scroll" ref="tableBox">
          <table v-if="tab === 'results'">
            <thead><tr><th>#</th><th>接口名称</th><th>方法</th><th>HTTP</th><th>耗时</th><th>验证结果</th><th></th></tr></thead>
            <tbody>
              <tr v-for="item in visible" :key="item.endpointId" :id="'api-row-' + item.endpointId" :class="{picked: item.endpointId === detail?.endpointId}"
                @click="inspect(item)">
                <td>{{ item.index }}</td>
                <td><button class="plain" :aria-label="'查看' + item.name">{{ item.name }}</button></td>
                <td><code :class="item.method">{{ item.method }}</code></td>
                <td :class="{fail: item.httpStatus >= 400}">{{ item.httpStatus ?? '—' }}</td>
                <td>{{ item.duration }}</td>
                <td><span :class="['line', item.state]"><Icon :name="item.state" :size="15"/>{{ item.label }}</span></td>
                <td><Icon name="chevron" :size="14"/></td>
              </tr>
            </tbody>
          </table>
          <table v-else class="data">
            <thead><tr><th v-for="label in tabs[tab].fields" :key="label">{{ label }}</th></tr></thead>
            <tbody><tr v-for="(row,index) in visible" :key="index">
              <td v-for="(_,key) in tabs[tab].fields" :key="key"><span class="line">{{ row[key] || '—' }}
                <button v-if="row[key] && ['id','downTopic','upTopic'].includes(key)" class="icon" :aria-label="'复制' + tabs[tab].fields[key]" @click="copy(row[key])"><Icon name="copy" :size="14"/></button>
              </span></td>
            </tr></tbody>
          </table>
          <div v-if="!visible.length" class="empty">
            <Icon name="list" :size="30"/>
            {{ current.length ? '没有符合条件的记录' : !connected ? '登录目标后开始验证' : snapshot?.busy ? '正在处理…' : tab === 'results' ? '点击开始验证，选择需要检查的接口' : '点击上方获取按钮读取数据' }}
            <button v-if="current.length" @click="filter='all'; search=''">重置筛选</button>
          </div>
        </div>
        <footer class="line subdued">
          {{ filtered.length }} / {{ current.length }} 条
          <template v-if="pages > 1">
            <button class="push" :disabled="page <= 1" @click="page--">上一页</button>{{ page }} / {{ pages }}
            <button :disabled="page >= pages" @click="page++">下一页</button>
          </template>
          <span v-else-if="visible.length" class="push">{{ tab === 'results' ? '点击行查看接口详情' : '点击图标复制内容' }}</span>
        </footer>
        </template>
      </section>
      <aside>
        <section ref="inspector" class="sheet inspector" v-if="tab === 'results'">
          <div class="line"><h2><Icon name="code"/>接口详情</h2><button v-if="detail" class="icon push" aria-label="放大接口详情" @click="dialog='detail'"><Icon name="expand"/></button></div>
          <DetailInfo v-if="detail" :item="detail" @copy="copy"/>
          <p v-else class="subdued">暂无选中的接口</p>
        </section>
        <section class="sheet activity">
          <div class="line"><h2><Icon name="terminal"/>运行日志</h2>
            <button class="icon push" aria-label="清空日志" title="仅清空日志" :disabled="!logs.length" @click="clearLogs(); notify('已清空日志，保留表格')"><Icon name="clear"/></button>
            <button class="icon" aria-label="全部日志" @click="dialog='logs'"><Icon name="expand"/></button>
          </div>
          <LogList :items="logs.slice(0,4)"/>
        </section>
      </aside>
    </div>

    <dialog ref="modal" aria-labelledby="validation-title" @cancel.prevent="close" @click.self="close">
      <div class="dialog-body">
        <div class="line"><h2 id="validation-title">{{ titles[dialog] }}</h2>
          <button class="icon push" aria-label="关闭" @click="close"><Icon name="close" :size="19"/></button>
        </div>
        <template v-if="dialog === 'connect'">
          <div v-if="connected">
            <p>已连接 {{ snapshot.target }}</p>
            <p>退出登录会清除当前结果。切换目标前，请先导出需要保留的表格。</p>
            <div class="line end"><button class="push" @click="close">取消</button>
              <button class="danger" :disabled="busy || !available" @click="logout">更换连接 / 退出登录</button>
            </div>
          </div>
          <form v-else @submit.prevent="login">
            <fieldset :disabled="busy || !available">
              <div class="fields">
                <label><span>协议</span><select v-model="form.scheme"><option value="https">HTTPS</option><option value="http">HTTP（可信网络）</option></select></label>
                <label><span>目标主机</span><input v-model="form.host" required maxlength="253" placeholder="IP 或 ASCII DNS 名" autocomplete="off"></label>
                <label><span>端口</span><input v-model.number="form.port" type="number" required min="1" max="65535" step="1"></label>
                <label><span>用户名</span><input v-model="form.username" required maxlength="256" autocomplete="off"></label>
                <label><span>密码</span><input v-model="form.password" type="password" :required="!connected" maxlength="2048" autocomplete="new-password"></label>
                <label><span>凭据模式</span><select v-model="form.credentialMode"><option value="AES_CBC">AES-256-CBC（旧协议兼容）</option><option value="PLAIN">明文凭据</option></select></label>
                <label><span>登录格式</span><select v-model="form.loginFormat"><option value="FORM">站端表单</option><option value="LEGACY_QUERY">旧版查询参数</option><option value="JSON">POST JSON</option></select></label>
              </div>
              <p v-if="form.scheme === 'http'" class="validation-warning"><label><input v-model="form.allowInsecureHttp" type="checkbox" required> 我确认仅在可信网络使用 HTTP。AES 固定密钥不能保护链路中的凭据或 Token。</label></p>
              <p class="subdued">提交后立即清空密码，不保存用于续登。旧版查询格式可能被目标访问日志记录，不会失败后自动切换格式。</p>
              <button class="primary push" type="submit">{{ pending ? '正在登录…' : '登录目标' }}</button>
            </fieldset>
          </form>
        </template>
        <template v-if="dialog === 'verify' || dialog === 'auto'">
          <fieldset :disabled="pending">
            <div v-if="dialog === 'auto'" class="schedule">
              <label>Cron 表达式（5 或 6 个字段，不含年份）<input v-model.trim="cron" maxlength="128"></label>
              <div class="line">
                <button class="text" @click="cron='0 * * * * ?'">每分钟</button>
                <button class="text" @click="cron='0 */5 * * * ?'">每 5 分钟</button>
                <button class="push" :disabled="!cron || !canRun" @click="preview">校验并预览</button>
              </div>
              <p v-if="nextRun" role="status">下次执行 {{ nextRun }}</p>
              <p>仅执行 GET。离开页面后继续，服务重启或登录失效后停止，需手动重新登录。</p>
            </div>
            <div class="line section-title"><b>只读查询</b>
              <button class="text push" @click="selectedIds=readOnly.map(item => item.id)">全选 GET</button>
              <button class="text" @click="selectedIds=[]">清空</button>
            </div>
            <div class="checks">
              <label v-for="item in readOnly" :key="item.id"><input type="checkbox" v-model="selectedIds" :value="item.id">{{ item.name }}</label>
            </div>
            <details v-if="dialog === 'verify' && writes.length" class="writes">
              <summary>写入操作 · POST（{{ writeCount }} / {{ writes.length }}）可能影响真实设备</summary>
              <div class="checks">
                <label v-for="item in writes" :key="item.id"><input type="checkbox" v-model="selectedIds" :value="item.id">{{ item.name }}</label>
              </div>
            </details>
            <div class="line end"><span>已选 {{ selectedIds.length }} 项</span><button class="push" @click="close">取消</button>
              <button class="primary" :disabled="!canRun || !selectedIds.length || (dialog === 'auto' && !cron)" @click="runSelection">
                {{ dialog === 'auto' ? '启动自动检测' : '验证所选接口' }}
              </button>
            </div>
          </fieldset>
        </template>
        <template v-if="dialog === 'export'">
          <p>{{ tabs[tab].label }} · 导出全部 {{ current.length }} 条记录，包含筛选范围外的数据。</p>
          <label class="line">导出格式<select v-model="format"><option value="xlsx">Excel · .xlsx</option><option value="docx">Word · .docx</option></select></label>
          <div class="line end"><button class="push primary" :disabled="!canExport" @click="exportTable">导出当前表格</button></div>
        </template>
        <template v-if="dialog === 'detail'">
          <DetailInfo v-if="detail" :item="detail" @copy="copy"/>
          <p v-else>暂无接口详情</p>
        </template>
        <template v-if="dialog === 'logs'">
          <LogList :items="logs"/>
          <button :disabled="!logs.length" @click="clearLogs">清空日志</button>
        </template>
        <p v-if="error" class="notice" role="alert">{{ error.message }} · {{ error.code }} <small v-if="error.requestId">请求标识 {{ error.requestId }}</small></p>
        <div v-if="feedback" role="status">{{ feedback }}</div>
      </div>
    </dialog>
    <div class="toast" role="status" v-if="feedback && !dialog">{{ feedback }}</div>
  </div>
</template>

<style scoped src="../assets/styles/api-validation.css"></style>
