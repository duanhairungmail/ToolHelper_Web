<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import Icon from './ApiValidationIcon.vue'
import LogList from './ApiValidationLogs.vue'
import DeviceInfo from './DeviceMacDetail.vue'
import { useLogDrawer } from '../composables/useLogDrawer'
import { useDeviceMac, macColumns } from '../composables/useDeviceMac'
import { addressPrefix, describeMapping, macFields, macStates } from '../utils/deviceMacResults'

const { lines, append, clear } = useLogDrawer()
const logs = computed(() => [...lines.value].reverse())
const { rows, task, capabilities, error, notice, pending, loaded, available, selected, dirty, running, busy, canQuery,
  format, exportScope, columns, addRow, removeRow, save, reload, query, cancel, copyRow, download, observation, rowResult, querying } = useDeviceMac()
const titles = { detail: '设备详情', add: '新增设备', edit: '编辑设备', export: '导出台账',
  remove: '删除设备', reload: '重新加载台账', logs: '运行日志', info: '查询说明' }
const current = ref(null), search = ref(''), filter = ref('all'), station = ref('')
const scroll = ref(null), inspector = ref(null), modal = ref(null), view = ref(''), toast = ref('')
const form = ref({}), editId = ref(null)
const page = ref(1)
const pageSize = 50
const canAdd = computed(() => !busy.value && loaded.value && rows.value.length < (capabilities.value?.maxRows || 1000))
const canExport = computed(() => !busy.value && loaded.value && available.value && rows.value.length > 0)
const exportCount = computed(() => exportScope.value === 'selected' ? selected.value.length : rows.value.length)
const stations = computed(() => [...new Set(rows.value.map(row => row.stationName).filter(Boolean))])
const prefix = computed(() => addressPrefix(rows.value))
// 视图字段单独计算，保存、查询与导出只提交台账原始字段。
const devices = computed(() => rows.value.map((record, index) => {
  const result = rowResult(record)
  const observed = observation(record)
  const processing = querying(record)
  return { record, index, observed, processing, result, id: record.recordId, name: record.deviceName || '未命名设备',
    ip: record.ipAddress.trim(), mac: observed?.macAddress, station: record.stationName,
    ...describeMapping(result, observed, processing) }
}))
const counts = computed(() => {
  const totals = { all: devices.value.length, ok: 0, cached: 0, fail: 0, idle: 0, history: 0 }
  for (const row of devices.value) totals[row.state]++
  return totals
})
const states = computed(() => {
  const list = { ...macStates }
  if (!counts.value.history && filter.value !== 'history') delete list.history
  if (devices.value.some(row => row.state === 'idle' && (row.result || row.processing))) {
    list.idle = { ...list.idle, label: '未完成' }
  }
  return list
})
const filtered = computed(() => {
  const keyword = search.value.trim().toLowerCase()
  return devices.value.filter(row => (!station.value || row.station === station.value) &&
    (filter.value === 'all' || row.state === filter.value) &&
    (!keyword || [row.mac, ...macFields.map(([key]) => row.record[key])].some(v => v?.toLowerCase().includes(keyword))))
})
const pages = computed(() => Math.max(1, Math.ceil(filtered.value.length / pageSize)))
const visible = computed(() => filtered.value.slice((page.value - 1) * pageSize, page.value * pageSize))
const detail = computed(() => visible.value.find(row => row.id === current.value) ?? visible.value[0])
const checked = computed(() => visible.value.filter(row => selected.value.includes(row.id)).length)

watch([search, filter, station], () => { page.value = 1 }, { flush: 'sync' })
watch(pages, total => { page.value = Math.min(page.value, total) })
watch([page, search, filter, station], () => { if (scroll.value) scroll.value.scrollTop = 0 })
watch(stations, values => { if (!values.includes(station.value)) station.value = '' })
watch(loaded, ready => { if (ready) append('已加载设备台账，共 ' + rows.value.length + ' 条记录') }, { immediate: true })
watch(() => task.value?.taskId, id => { if (id && running.value) append('正在查询 ' + task.value.total + ' 条记录') })
watch(() => error.value?.message, message => { if (message) append(message) })
watch(notice, message => {
  if (!message) return
  notify(message)
  if (message !== '已复制') append(message)
})
let feedbackTimer
function notify(message) {
  toast.value = message
  clearTimeout(feedbackTimer)
  feedbackTimer = setTimeout(() => { toast.value = '' }, 2800)
}
function show(name) { view.value = name }
function close() { view.value = '' }
watch(view, name => {
  if (!name) modal.value.close()
  else {
    if (!modal.value.open) modal.value.showModal()
    if (name === 'add' || name === 'edit') modal.value.querySelector('input')?.focus()
  }
}, { flush: 'post' })
function reset(key = 'all') {
  filter.value = key
  search.value = ''
  station.value = ''
  page.value = 1
}
function inspect(row) {
  current.value = row.id
  if (!inspector.value?.offsetWidth) show('detail')
}
// 筛选条件可能隐藏目标，先确定目标所在页，再等待表格更新后滚动。
async function locate(row, open = true) {
  let index = filtered.value.findIndex(item => item.id === row.id)
  if (index < 0) { reset(); index = row.index }
  page.value = Math.floor(index / pageSize) + 1
  current.value = row.id
  await nextTick()
  if (open && !inspector.value?.offsetWidth) show('detail')
  else document.getElementById('device-' + row.id)?.scrollIntoView({ block: 'nearest' })
}
function checkAll(event) {
  const ids = new Set(selected.value)
  for (const row of visible.value) {
    if (event.target.checked) ids.add(row.id)
    else ids.delete(row.id)
  }
  selected.value = [...ids]
}
function edit(row) {
  editId.value = row?.id
  form.value = Object.fromEntries(macFields.map(([key]) => [key, row?.record[key] || '']))
  show(row ? 'edit' : 'add')
}
function applyEdit() {
  if (busy.value) return
  const row = editId.value ? rows.value.find(item => item.recordId === editId.value) : addRow()
  if (!row) return
  Object.assign(row, form.value)
  close()
  locate(devices.value.find(item => item.id === row.recordId), false)
  notify('已更新草稿，点击「保存台账」保留更改')
}
function remove() {
  if (busy.value || !detail.value) return
  removeRow(detail.value.record)
  close()
  notify('已从草稿删除设备')
}
async function reloadLedger() {
  if (await reload()) { reset(); close() }
}
function openExport() {
  exportScope.value = selected.value.length ? 'selected' : 'all'
  show('export')
}
async function exportTable() {
  if (await download() && view.value === 'export') close()
}
async function copyIp(ip) {
  try { await navigator.clipboard.writeText(ip); notify('已复制') }
  catch { notify('浏览器未允许复制，请手动选取 IP 地址') }
}
function leave() { return !dirty.value || window.confirm('当前台账尚未保存。离开后本次应用内仍保留草稿，关闭或刷新浏览器将丢失，是否离开？') }
function unload(event) { if (dirty.value) { event.preventDefault(); event.returnValue = '' } }
onBeforeRouteLeave(leave)
onBeforeRouteUpdate((to, from) => to.path === from.path || leave())
onMounted(() => window.addEventListener('beforeunload', unload))
onUnmounted(() => { clearTimeout(feedbackTimer); window.removeEventListener('beforeunload', unload) })
</script>

<template>
  <div class="api-workbench mac-workbench">
    <header class="title line">
      <h1>获取设备 MAC 地址</h1>
      <button class="target" @click="show('info')">
        <i class="dot" :class="{online: available && capabilities?.supported}"></i>
        {{ !available ? (error ? '本机服务不可用' : '正在连接') : capabilities?.supported ? '本机服务可用' : '当前系统不支持' }}
        <code v-if="capabilities?.supported">Windows IPv4</code><Icon name="http" :size="14"/>
      </button>
      <div class="actions line push">
        <span v-if="loaded" class="subdued line save-status" :class="{changed: dirty}"><Icon :name="dirty ? 'edit' : 'check'" :size="14"/>{{ dirty ? '未保存' : '已保存' }}</span>
        <button :disabled="busy || !loaded || !available || !dirty" @click="save"><Icon name="save"/>保存台账</button>
        <button v-if="running" class="danger" :disabled="pending || !available || task.status === 'CANCELLING'" @click="cancel">
          <Icon name="stop"/>{{ task.status === 'CANCELLING' ? '正在停止…' : '停止查询' }}
        </button>
        <button v-else class="primary" :disabled="!canQuery || !rows.length" title="查询全部台账，包含筛选范围外的设备" @click="query()"><Icon name="play" :size="14"/>全部通信</button>
      </div>
    </header>
    <div v-if="error && !view" class="notice" role="alert">{{ error.message }} {{ error.code }} <small v-if="error.requestId">请求标识 {{ error.requestId }}</small></div>
    <div v-if="task?.errorCode" class="notice" role="alert">{{ task.message }} · {{ task.errorCode }}</div>
    <div v-if="running" class="running line" role="status">
      <Icon name="pulse"/>{{ task.status === 'CANCELLING' ? '正在停止并清理' : '正在查询 MAC 地址' }}
      <progress :max="task.total" :value="task.done"></progress>已处理 {{ task.done }} / {{ task.total }} 条
    </div>
    <section class="sheet summary">
      <div class="overview">
        <div class="line"><h2>设备概览</h2><span class="subdued">{{ stations.length }} 个站点</span></div>
        <div class="stats" :class="{ 'has-history': states.history }">
          <button v-for="(state,key) in states" :key="key" :class="['stat', key]" :aria-pressed="filter === key"
            @click="reset(filter === key ? 'all' : key)">
            <span class="line"><Icon :name="state.icon" :size="15"/>{{ state.label }}</span><b>{{ counts[key] }}</b>
          </button>
        </div>
      </div>
      <div class="distribution">
        <div class="line"><h2>{{ prefix ? 'IP 地址分布' : '设备状态分布' }}</h2>
          <code class="subdued push">{{ prefix || '按台账序号' }}</code>
        </div>
        <div class="tiles" v-if="devices.length">
          <button v-for="(row,i) in devices" :key="row.id" :class="[row.state, { processing: row.processing }]"
            :title="[row.ip, row.name, row.label].join(' · ')"
            :aria-label="'定位 ' + row.name + ' ' + row.ip" :aria-pressed="detail?.id === row.id" @click="locate(row)">
            {{ prefix ? row.ip.split('.').at(-1) : i + 1 }}
          </button>
        </div>
        <p v-else class="subdued">{{ loaded ? '新增设备后可在这里定位记录' : '等待加载台账' }}</p>
      </div>
    </section>

    <div class="content-grid">
      <section class="results sheet">
        <div class="ledger-head line">
          <h2><Icon name="list" :size="18"/>设备台账 <small>{{ rows.length }}</small></h2>
          <div class="line push">
            <button class="icon" title="重新加载台账" aria-label="重新加载台账" :disabled="busy" @click="dirty ? show('reload') : reloadLedger()"><Icon name="refresh"/></button>
            <button class="export add" :disabled="!canAdd" @click="edit()"><Icon name="plus"/>新增设备</button>
            <button class="export" :disabled="!canExport" @click="openExport"><Icon name="export"/>导出</button>
          </div>
        </div>
        <div class="tools line">
          <label class="search"><Icon name="search"/><input type="search" aria-label="搜索设备" placeholder="搜索设备名称、IP、MAC 或序列号" v-model="search"></label>
          <select v-model="station" class="push" aria-label="筛选站点">
            <option value="">全部站点</option>
            <option v-for="item in stations" :key="item">{{ item }}</option>
          </select>
          <select v-model="filter" aria-label="筛选状态">
            <option v-for="(state,key) in states" :key="key" :value="key">{{ key === 'all' ? '全部状态' : state.label }}</option>
          </select>
        </div>
        <div ref="scroll" class="scroll">
          <table class="data ledger" v-if="visible.length">
            <thead><tr>
              <th class="select-cell"><input type="checkbox" aria-label="全选当前页" :checked="checked === visible.length"
                :indeterminate="checked > 0 && checked < visible.length" @change="checkAll"></th>
              <th>设备名称</th><th>站名</th><th>IP 地址</th><th>MAC 地址</th><th>查询状态</th><th>操作</th>
            </tr></thead>
            <tbody>
              <tr v-for="row in visible" :key="row.id" :id="'device-' + row.id" :class="{picked: detail?.id === row.id}" @click="inspect(row)">
                <td class="select-cell" @click.stop><input type="checkbox" :value="row.id" v-model="selected" :aria-label="'选择 ' + row.name + row.ip"></td>
                <td><button class="plain" :title="row.name">{{ row.name }}</button></td>
                <td :title="row.station">{{ row.station || '—' }}</td>
                <td :title="row.ip"><code>{{ row.ip || '—' }}</code></td>
                <td><div class="line">
                  <code v-if="!row.mac || row.state === 'fail' || row.state === 'idle'">{{ row.mac ? '历史值见详情' : '—' }}</code>
                  <template v-else><code>{{ row.mac }}</code><button class="icon" :disabled="pending" :aria-label="'复制 MAC ' + row.mac"
                  title="复制 MAC 地址" @click.stop="copyRow(row.record, true)"><Icon name="copy" :size="14"/></button></template>
                </div></td>
                <td>
                  <span v-if="row.processing" class="line http"><Icon name="pulse" :size="15"/>查询中</span>
                  <span v-else :class="['line',row.state]" :title="row.result?.message"><Icon :name="states[row.state].icon" :size="15"/>{{ row.label }}</span>
                </td>
                <td><button class="text" :disabled="!canQuery || !row.ip" @click.stop="query(row.record)">通信</button></td>
              </tr>
            </tbody>
          </table>
          <div class="empty" v-else><Icon name="list" :size="30"/>
            {{ !loaded ? (error ? '台账加载失败' : '正在加载台账…') : rows.length ? '没有符合条件的设备' : '暂无设备，请先新增台账记录' }}
            <button v-if="rows.length" @click="reset()">重置筛选</button>
            <button v-else-if="loaded" :disabled="!canAdd" @click="edit()">新增设备</button>
            <button v-else-if="error" :disabled="busy" @click="reloadLedger">重新加载</button>
          </div>
        </div>
        <footer class="line subdued">
          显示 {{ filtered.length }} / {{ rows.length }} 台 <span>已选 {{ selected.length }} 台</span>
          <button v-if="selected.length" class="text" @click="selected = []">取消选择</button>
          <div v-if="pages > 1" class="line push">
            <button :disabled="page <= 1" @click="page--">上一页</button>{{ page }} / {{ pages }}
            <button :disabled="page >= pages" @click="page++">下一页</button>
          </div>
          <span v-else class="push">点击行查看设备详情</span>
        </footer>
      </section>
      <aside>
        <section class="sheet inspector" ref="inspector">
          <div class="line"><h2><Icon name="server"/>设备详情</h2>
            <button class="icon push" title="放大详情" aria-label="放大详情" :disabled="!detail" @click="show('detail')"><Icon name="expand"/></button>
          </div>
          <DeviceInfo v-if="detail" :row="detail" :busy="busy" @copy="copyRow(detail.record, $event)" @copy-ip="copyIp(detail.ip)" @edit="edit(detail)" @remove="show('remove')"/>
          <p class="subdued" v-else>暂无选中的设备</p>
        </section>
        <section class="sheet activity">
          <div class="line"><h2><Icon name="terminal"/>运行日志</h2>
            <button class="icon push" aria-label="清空日志" title="清空日志" :disabled="!logs.length" @click="clear"><Icon name="clear"/></button>
            <button class="icon" aria-label="全部日志" title="全部日志" @click="show('logs')"><Icon name="expand"/></button>
          </div>
          <LogList :items="logs.slice(0,3)"/>
        </section>
      </aside>
    </div>

    <dialog ref="modal" aria-labelledby="dialog-title" @click.self="close" @cancel.prevent="close">
      <div class="dialog-body">
        <div class="line"><h2 id="dialog-title">{{ titles[view] }}</h2><button class="icon push" aria-label="关闭" @click="close"><Icon name="close" :size="19"/></button></div>
        <DeviceInfo v-if="view === 'detail' && detail" :row="detail" :busy="busy" @copy="copyRow(detail.record, $event)" @copy-ip="copyIp(detail.ip)" @edit="edit(detail)" @remove="show('remove')"/>
        <LogList v-else-if="view === 'logs'" :items="logs"/>
        <form v-else-if="view === 'edit' || view === 'add'" @submit.prevent="applyEdit">
          <div class="record-form">
            <label v-for="[key,label] in macFields" :key="key">{{ label }}
              <input v-model.trim="form[key]" maxlength="256" :placeholder="key === 'ipAddress' ? '192.168.10.35' : '请输入' + label">
            </label>
          </div>
          <p>更改 IP 地址后，需重新查询该设备的 MAC 地址。</p>
          <div class="line end"><button type="button" class="push" @click="close">取消</button><button class="primary" :disabled="busy || (view === 'add' && !canAdd)">{{ view === 'edit' ? '应用更改' : '加入台账草稿' }}</button></div>
        </form>
        <form v-else-if="view === 'export'" @submit.prevent="exportTable">
          <div class="record-form">
            <label>文件格式<select v-model="format"><option value="xlsx">Excel (.xlsx)</option><option value="docx">Word (.docx)</option></select></label>
            <label>导出范围<select v-model="exportScope"><option value="all">全部设备 ({{ rows.length }})</option><option value="selected" :disabled="!selected.length">已选设备 ({{ selected.length }})</option></select></label>
          </div>
          <h2 class="section-title">导出列</h2>
          <div class="checks">
            <label v-for="[key,label] in macColumns" :key="key"><input type="checkbox" v-model="columns" :value="key" :disabled="key === 'index'">{{ label }}</label>
          </div>
          <p>导出当前草稿，全部设备包含筛选范围外的行。历史观察值不代表设备当前在线。</p>
          <div class="line end"><button type="button" class="push" @click="close">取消</button><button class="primary" :disabled="!canExport || !exportCount">导出 {{ exportCount }} 条</button></div>
        </form>
        <template v-else-if="view === 'remove' || view === 'reload'">
          <p>{{ view === 'remove' ? '从台账草稿删除 ' + detail?.name + '（' + detail?.ip + '）？' : '重新加载将丢弃未保存的更改，恢复上次保存的台账。' }}</p>
          <div class="line end"><button class="push" @click="close">取消</button>
            <button class="danger" :disabled="busy" @click="view === 'remove' ? remove() : reloadLedger()">{{ view === 'remove' ? '确认删除' : '重新加载' }}</button>
          </div>
        </template>
        <template v-else-if="view === 'info'">
          <p>查询 Windows 本机直连局域网的 IPv4 与 MAC 映射。跨网段经过网关时无法获取目标的真实 MAC，代理 ARP 也可能返回代理地址。</p>
          <p>通信只更新草稿，点击「保存台账」后才写入本机。缓存和历史记录不能证明设备当前在线。</p>
          <p v-if="capabilities">最多 {{ capabilities.maxRows }} 条 · 并发 {{ capabilities.concurrency }} 个目标 · 单目标超时 {{ capabilities.timeoutSeconds }} 秒。{{ capabilities.message }}</p>
        </template>
        <p v-if="error" class="notice" role="alert">{{ error.message }} {{ error.code }} <small v-if="error.requestId">请求标识 {{ error.requestId }}</small></p>
        <div class="toast" role="status" v-if="toast">{{ toast }}</div>
      </div>
    </dialog>
    <div class="toast" role="status" v-if="toast && !view">{{ toast }}</div>
  </div>
</template>

<style scoped src="../assets/styles/api-validation.css"></style>
<style scoped src="../assets/styles/device-mac.css"></style>
