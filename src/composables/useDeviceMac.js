import { computed, onMounted, onUnmounted, ref } from 'vue'
import { describeMapping } from '../utils/deviceMacResults.js'
import { deviceMacApi } from '../api/deviceMac.js'

export const macColumns = [
  ['index', '序号'], ['stationName', '站名'], ['ipAddress', 'IP地址'], ['deviceName', '设备名'],
  ['deviceModel', '设备型号'], ['serialNumber', '设备序列号'], ['macAddress', '设备MAC地址'], ['location', '安装位置'],
  ['status', '观察状态'], ['checkedAt', '查询时间']
]
export function createMacDraft() {
  return { rows: ref([]), revision: ref('initial'), baseline: ref('[]'), loaded: ref(false), task: ref(null), results: ref(new Map()), targets: ref(new Set()) }
}
// 草稿只在当前页面进程内存保留；切换工具后返回可继续查看，不写 localStorage。
const sharedDraft = createMacDraft()
const copy = value => JSON.parse(JSON.stringify(value))
const activeStatus = value => ['QUEUED', 'RUNNING', 'CANCELLING'].includes(value)

// 概览显示整个台账，日志只统计这次提交的行，保留取消与跳过的区别。
function querySummary(job) {
  const status = { CANCELLED: '已取消', FAILED: '失败', COMPLETED: '结束' }
  const labels = { MAPPING_FOUND: '映射', CACHED_MAPPING: '缓存', QUERY_TIMEOUT: '超时', QUERY_CANCELLED: '取消', SKIPPED: '跳过' }
  const counts = new Map()
  for (const item of job.results || []) {
    const label = labels[item.status] || '失败'
    counts.set(label, (counts.get(label) || 0) + 1)
  }
  const summary = [...counts].map(([label, total]) => label + ' ' + total)
  return [`查询${status[job.status] || job.status} ${job.done}/${job.total}`, ...summary, job.message].filter(Boolean).join(' · ')
}

export function useDeviceMac(api = deviceMacApi, draft = sharedDraft) {
  const { rows, revision, baseline, loaded, task, results, targets } = draft
  const capabilities = ref(null), error = ref(null), pending = ref(false), available = ref(false), notice = ref('')
  const selected = ref([]), format = ref('xlsx'), exportScope = ref('all')
  const columns = ref(macColumns.slice(0, 8).map(item => item[0]))
  const dirty = computed(() => JSON.stringify(rows.value) !== baseline.value)
  const running = computed(() => activeStatus(task.value?.status))
  const busy = computed(() => pending.value || running.value)
  const canQuery = computed(() => available.value && loaded.value && capabilities.value?.supported && !busy.value)
  let timer, disposed = false, refreshing = false, refreshError
  const controller = new AbortController(), signal = controller.signal
  function apply(job, items) {
    // 只有本页发起的任务才知道具体目标。恢复其他窗口的任务时只显示已返回的行。
    if (job.taskId !== task.value?.taskId) {
      targets.value = new Set(items?.map(item => item.recordId))
      for (const id of targets.value) results.value.delete(id)
    }
    task.value = job
    const byId = new Map(rows.value.map(row => [row.recordId, row]))
    for (const result of job.results || []) {
      const row = byId.get(result.recordId)
      if (!row || row.ipAddress.trim() !== result.ipAddress) continue
      targets.value.delete(result.recordId)
      // 轮询返回累计结果，单行重查时保留其他设备本次使用期间的查询状态。
      if (results.value.get(result.recordId)?.taskId === job.taskId) continue
      results.value.set(result.recordId, { taskId: job.taskId, result })
      if (result.observation) row.lastObservation = copy(result.observation)
    }
    if (!activeStatus(job.status)) notice.value = querySummary(job)
  }
  function acceptLedger(ledger) {
    rows.value = copy(ledger.records); revision.value = ledger.revision
    baseline.value = JSON.stringify(rows.value); loaded.value = true
    results.value.clear(); targets.value.clear(); task.value = null
  }
  async function refresh() {
    if (disposed || refreshing) return
    refreshing = true
    try {
      const caps = await api.capabilities(signal)
      if (disposed) return
      capabilities.value = caps
      if (!loaded.value) {
        const ledger = await api.ledger(signal)
        if (disposed) return
        acceptLedger(ledger)
      }
      const active = await api.active(signal)
      let job = active
      if (!job && task.value?.taskId && activeStatus(task.value.status)) {
        try { job = await api.task(task.value.taskId, signal) }
        catch (failure) { if (failure.status === 404) { if (!disposed) { task.value = null; notice.value = '任务已失效或服务已重启；未自动重发查询' } } else throw failure }
      }
      if (!disposed && job) apply(job)
      if (!disposed) {
        available.value = true
        if (error.value === refreshError) error.value = null
      }
    } catch (failure) { if (!disposed) { available.value = false; error.value = failure; refreshError = error.value } }
    finally {
      refreshing = false
      clearTimeout(timer)
      if (!disposed) timer = setTimeout(refresh, running.value ? 1000 : 5000)
    }
  }
  async function perform(action) {
    if (disposed || pending.value) return false
    pending.value = true; error.value = null; notice.value = ''
    try { await action(); return true }
    catch (failure) { if (!disposed) error.value = failure; return false }
    finally { pending.value = false; if (!disposed) await refresh() }
  }
  function addRow() {
    if (busy.value || !loaded.value || rows.value.length >= (capabilities.value?.maxRows || 1000)) return
    rows.value.push({ recordId: crypto.randomUUID(), stationName: '', ipAddress: '', deviceName: '', deviceModel: '', serialNumber: '', location: '', lastObservation: null })
    return rows.value.at(-1)
  }
  function removeRow(row) {
    if (busy.value) return
    results.value.delete(row.recordId)
    rows.value = rows.value.filter(item => item.recordId !== row.recordId)
    selected.value = selected.value.filter(id => id !== row.recordId)
  }
  const save = () => busy.value || !loaded.value ? undefined : perform(async () => {
    const result = await api.save({ expectedRevision: revision.value, records: copy(rows.value) }, signal)
    if (!disposed) { revision.value = result.revision; baseline.value = JSON.stringify(result.records); notice.value = '台账已保存到项目数据目录' }
  })
  async function reload() {
    if (busy.value) return false
    return perform(async () => { const result = await api.ledger(signal); if (!disposed) { acceptLedger(result); selected.value = []; notice.value = '已重新加载台账' } })
  }
  async function query(row) {
    if (!canQuery.value) return
    const items = (row ? [row] : rows.value).map(item => ({ recordId: item.recordId, ipAddress: item.ipAddress.trim() }))
    if (!items.length) return
    await perform(async () => {
      const job = await api.submit({ requestKey: crypto.randomUUID(), items }, signal)
      if (!disposed) apply(job, items)
    })
  }
  const cancel = () => !running.value ? undefined : perform(async () => { const job = await api.cancel(task.value.taskId, signal); if (!disposed) apply(job) })
  function rowResult(row) {
    const result = results.value.get(row.recordId)?.result
    return result?.ipAddress === row.ipAddress.trim() ? result : null
  }
  function querying(row) { return running.value && targets.value.has(row.recordId) }
  function observation(row) { return row.lastObservation?.ipAddress === row.ipAddress.trim() ? row.lastObservation : null }
  function stateText(row) {
    const result = rowResult(row)
    if (result) return result.message || describeMapping(result).label
    if (querying(row)) return '查询中'
    return observation(row) ? '历史观察值' : '未查询'
  }
  async function copyRow(row, macOnly = false) {
    await perform(async () => {
      const o = observation(row)
      if (macOnly && !o) throw { message: '没有可复制的 MAC 地址', code: 'NO_MAC' }
      const text = macOnly ? o.macAddress : [row.stationName, row.ipAddress, row.deviceName, row.deviceModel, row.serialNumber, o?.macAddress || '', row.location].join('\t')
      await navigator.clipboard.writeText(text); notice.value = '已复制'
    })
  }
  async function download() {
    if (busy.value || !loaded.value) return false
    const records = copy(exportScope.value === 'selected' ? rows.value.filter(row => selected.value.includes(row.recordId)) : rows.value)
    if (!records.length) { error.value = { message: '请选择需要导出的记录', code: 'NO_EXPORT_DATA' }; return }
    return perform(async () => {
      const result = await api.download({ format: format.value, columns: [...columns.value], records }, signal)
      if (disposed) return
      const url = URL.createObjectURL(result.blob), anchor = document.createElement('a')
      anchor.href = url; anchor.download = result.filename; document.body.appendChild(anchor); anchor.click(); anchor.remove()
      setTimeout(() => URL.revokeObjectURL(url), 1000); notice.value = '导出文件已生成'
    })
  }
  onMounted(refresh)
  onUnmounted(() => { disposed = true; clearTimeout(timer); controller.abort() })
  return { rows, task, capabilities, error, notice, pending, loaded, available, selected, dirty, running, busy, canQuery,
    querying, format, exportScope, columns, refresh, addRow, removeRow, save, reload, query, cancel, copyRow, download, observation, stateText, rowResult }
}
