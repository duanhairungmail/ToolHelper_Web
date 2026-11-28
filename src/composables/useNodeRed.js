import { computed, onMounted, onUnmounted, ref } from 'vue'
import { nodeRedApi } from '../api/nodeRed.js'
import { validNodeRedMessage } from '../utils/nodeRedBridge.js'

export function useNodeRed(api = nodeRedApi) {
  const status = ref(null), error = ref(null), notice = ref(''), task = ref(null), pending = ref(false)
  const iframe = ref(null), editor = ref(null), ready = ref(false), dirty = ref(null), workspace = ref('工作区')
  const deploying = ref(false), deploymentState = ref(''), logs = ref([]), update = ref(null), port = ref(''), httpKey = ref('')
  const statusUnknown = ref(false)
  const canEdit = computed(() => ready.value && !pending.value && !statusUnknown.value && status.value?.engine === 'RUNNING')
  const lifecycle = new AbortController()
  const requests = new Map()
  let disposed = false, poll, handshake, lastHeartbeat = 0

  function fail(failure) { if (!disposed) error.value = failure }
  function resetBridge() {
    ready.value = false; editor.value = null; dirty.value = null; clearTimeout(handshake)
    for (const entry of requests.values()) clearTimeout(entry.timer)
    requests.clear(); deploying.value = false
  }
  async function load() {
    try {
      const value = await api.status(lifecycle.signal)
      if (disposed) return
      status.value = value; statusUnknown.value = false
      if (editor.value && value.engine !== 'RUNNING') ready.value = false
      if (value.activeTask && !pending.value) followTask(value.activeTask).catch(fail)
    } catch (failure) { statusUnknown.value = true; ready.value = false; fail(failure) }
  }
  async function connect() {
    if (disposed || pending.value) return
    if (editor.value && dirty.value !== false && !globalThis.confirm('重新连接会丢失当前未部署修改，是否继续？')) return
    error.value = null
    try {
      const session = await api.editorSession(window.location.origin, lifecycle.signal)
      if (disposed) return
      const target = new URL(session.url)
      if (target.origin !== session.editorOrigin || target.hostname !== window.location.hostname
          || target.pathname !== '/bootstrap' || target.protocol !== 'http:') throw new Error('编辑器入口校验失败')
      resetBridge(); editor.value = session
      handshake = setTimeout(() => { ready.value = false; error.value = new Error('编辑器尚未完成连接，请检查引擎状态并重新连接') }, 30_000)
    } catch (failure) { fail(failure) }
  }
  const delay = () => new Promise(resolve => {
    const done = () => { clearTimeout(timer); lifecycle.signal.removeEventListener('abort', done); resolve() }
    const timer = setTimeout(done, 400)
    lifecycle.signal.addEventListener('abort', done, { once: true })
  })
  async function followTask(initial) {
    pending.value = true; task.value = initial
    try {
      while (!disposed && ['RUNNING', 'QUEUED'].includes(task.value.status)) {
        await delay()
        if (disposed) return
        task.value = await api.task(initial.taskId, lifecycle.signal)
      }
      if (disposed) return
      if (task.value.status !== 'SUCCEEDED') {
        const failure = new Error(task.value.error?.message || task.value.message)
        failure.code = task.value.error?.code; throw failure
      }
      notice.value = task.value.result?.message || '操作完成'
    } finally { pending.value = false }
  }
  async function command(action) {
    if (pending.value || disposed) return
    let confirmed = false
    const descriptions = {
      stop: '停止引擎将结束全部当前运行流程。是否继续？',
      update: '更新前将保存完整数据快照；更新后引擎保持停止。是否继续？',
      'remove-environment': '移除运行环境，保留已部署流程、凭据和完整快照。是否继续？'
    }
    const startingFlows = action === 'prepare' && status.value?.engine !== 'RUNNING' && status.value?.hasFlows
    const prompt = startingFlows ? '启动将恢复全部已部署流程，可能连接设备或执行操作。是否继续？' : descriptions[action]
    if (prompt) {
      if (editor.value && dirty.value !== false && !globalThis.confirm('当前存在未部署修改或状态未同步，继续可能丢失修改。是否继续？')) return
      if (!globalThis.confirm(prompt)) return
      confirmed = true
    }
    error.value = null; notice.value = ''; pending.value = true
    try {
      const initial = await api.command(action, {
        port: port.value === '' ? null : Number(port.value), confirmed,
        expectedRevision: status.value?.installation?.revision || null,
        expectedBuildId: update.value?.release?.buildId || null,
        expectedInstanceId: status.value?.instanceId || null
      }, lifecycle.signal)
      await followTask(initial)
      await load()
      if (disposed) return
      if (action === 'prepare') await connect()
      if (['stop', 'update', 'remove-environment'].includes(action)) resetBridge()
      if (action === 'update') update.value = null
    } catch (failure) { fail(failure); await load() }
    finally { pending.value = false }
  }
  function action(actionName, deployType = 'full') {
    if (!canEdit.value || (actionName === 'deploy' && deploying.value)) return
    const requestId = crypto.randomUUID()
    if (actionName === 'deploy') { deploying.value = true; deploymentState.value = '等待部署结果（请完成编辑器中的确认）' }
    const timer = setTimeout(() => {
      requests.delete(requestId)
      if (actionName === 'deploy') { deploying.value = false; deploymentState.value = '部署结果未知，请核对编辑器；未自动重试' }
      else notice.value = '编辑器动作响应超时，请核对当前对话框'
    }, actionName === 'deploy' ? 65_000 : 10_000)
    requests.set(requestId, { timer, action: actionName })
    iframe.value?.contentWindow?.postMessage({ channel: 'toolhelper-nodered', instanceId: editor.value.instanceId,
      bridgeVersion: 1, requestId, action: actionName, deployType }, editor.value.editorOrigin)
  }
  function message(event) {
    if (!validNodeRedMessage(event, editor.value, iframe.value?.contentWindow)) return
    const data = event.data
    if (data.type === 'ready') { clearTimeout(handshake); ready.value = true; lastHeartbeat = Date.now(); error.value = null }
    if (data.type === 'state') { dirty.value = data.dirty; workspace.value = data.workspace; ready.value = data.connected; lastHeartbeat = Date.now() }
    if (data.type === 'expired') { ready.value = false; error.value = new Error('编辑器会话已过期，请重新连接；部署不会自动重放') }
    if (data.type === 'result') {
      const entry = requests.get(data.requestId)
      if (!entry) return
      clearTimeout(entry.timer); requests.delete(data.requestId)
      if (entry.action === 'deploy') { deploying.value = false; deploymentState.value = data.message }
      else notice.value = data.message
      if (data.status === 'FAILED') error.value = new Error(data.message)
    }
  }
  async function checkUpdate() { try { update.value = await api.updateCheck(lifecycle.signal) } catch (failure) { fail(failure) } }
  async function loadLogs() { try { logs.value = await api.logs(lifecycle.signal) } catch (failure) { fail(failure) } }
  async function showHttpKey() { try { httpKey.value = (await api.httpCredentials(lifecycle.signal)).flowKey } catch (failure) { fail(failure) } }
  function beforeUnload(event) { if (editor.value && dirty.value !== false) { event.preventDefault(); event.returnValue = '' } }
  onMounted(async () => {
    window.addEventListener('message', message); window.addEventListener('beforeunload', beforeUnload)
    await load()
    if (!disposed && status.value?.engine === 'RUNNING' && !pending.value) await connect()
    if (disposed) return
    poll = setInterval(() => { if (!pending.value) load(); if (ready.value && Date.now() - lastHeartbeat > 15_000) ready.value = false }, 5000)
  })
  onUnmounted(() => {
    disposed = true; lifecycle.abort(); clearInterval(poll); resetBridge()
    window.removeEventListener('message', message); window.removeEventListener('beforeunload', beforeUnload)
  })
  return { status, error, notice, task, pending, iframe, editor, ready, dirty, workspace, canEdit, deploying,
    deploymentState, logs, update, port, httpKey, statusUnknown, load, connect, command, action, checkUpdate, loadLogs, showHttpKey }
}
