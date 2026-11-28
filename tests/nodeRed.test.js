import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createNodeRedApi } from '../src/api/nodeRed.js'
import { validNodeRedMessage } from '../src/utils/nodeRedBridge.js'
import { createRenderer, markRaw } from 'vue'
import { useNodeRed } from '../src/composables/useNodeRed.js'

test('Node-RED API：GET可恢复本机会话，初始化和部署相关POST不重放', async () => {
  const calls = []
  const api = createNodeRedApi(async (url, options) => {
    calls.push({ url, options })
    if (url.endsWith('/session')) return { data: { token: 'local-session' } }
    if (url.endsWith('/status') && calls.filter(c => c.url.endsWith('/status')).length === 1) throw Object.assign(new Error('expired'), { status: 401 })
    if (options.method === 'POST') throw Object.assign(new Error('unknown'), { status: 401 })
    return { data: { engine: 'STOPPED' } }
  })
  assert.equal((await api.status()).engine, 'STOPPED')
  await assert.rejects(api.command('prepare', { confirmed: true }), /unknown/)
  assert.equal(calls.filter(c => c.url.endsWith('/prepare')).length, 1)
  const mutation = calls.find(c => c.url.endsWith('/prepare'))
  assert.equal(mutation.options.headers['X-ToolHelper-Session'], 'local-session')
  assert.match(mutation.options.headers['Idempotency-Key'], /^[a-f0-9-]{36}$/)
})

test('Node-RED消息桥拒绝其他Origin、窗口、旧实例、未知动作结果与畸形字段', () => {
  const source = {}, session = { editorOrigin: 'http://127.0.0.1:23000', instanceId: 'current' }
  const event = { source, origin: session.editorOrigin, data: { channel: 'toolhelper-nodered', bridgeVersion: 1,
    instanceId: 'current', type: 'state', workspace: '流程1', dirty: true, connected: true } }
  assert.equal(validNodeRedMessage(event, session, source), true)
  assert.equal(validNodeRedMessage({ ...event, origin: 'http://evil.example' }, session, source), false)
  assert.equal(validNodeRedMessage(event, session, {}), false)
  assert.equal(validNodeRedMessage({ ...event, data: { ...event.data, instanceId: 'old' } }, session, source), false)
  assert.equal(validNodeRedMessage({ ...event, data: { ...event.data, dirty: 'false' } }, session, source), false)
  assert.equal(validNodeRedMessage({ ...event, data: { ...event.data, type: 'result', status: 'SUCCESS' } }, session, source), false)
})

test('工作台读取不启动引擎，启动已有流程需确认；部署仅在真实结果返回后结束等待', async () => {
  const previousWindow = globalThis.window, previousConfirm = globalThis.confirm
  const target = new EventTarget(); target.location = { origin: 'http://127.0.0.1:5173', hostname: '127.0.0.1' }
  globalThis.window = target; globalThis.confirm = () => false
  let state, started = 0, engine = 'STOPPED', sent
  const session = { url: 'http://127.0.0.1:23000/bootstrap?ticket=test', editorOrigin: 'http://127.0.0.1:23000', instanceId: 'fixture' }
  const api = {
    status: async () => ({ engine, hasFlows: true, supported: true, installed: true }),
    command: async () => { started++; engine = 'RUNNING'; return { taskId: 'task', status: 'SUCCEEDED', result: {} } },
    editorSession: async () => session
  }
  const renderer = createRenderer({ createComment: () => ({}), insert() {}, remove() {}, parentNode() {}, nextSibling() {} })
  const app = renderer.createApp({ setup() { state = useNodeRed(api); return () => null } })
  app.mount({})
  const source = markRaw({ postMessage: value => { sent = value } })
  const send = data => {
    const event = new Event('message')
    Object.assign(event, { source, origin: session.editorOrigin, data: { channel: 'toolhelper-nodered', instanceId: 'fixture', bridgeVersion: 1, ...data } })
    target.dispatchEvent(event)
  }
  try {
    await new Promise(resolve => setImmediate(resolve)); assert.equal(started, 0)
    await state.command('prepare'); assert.equal(started, 0)
    globalThis.confirm = () => true
    await state.command('prepare'); assert.equal(started, 1)
    state.iframe.value = { contentWindow: source }
    send({ type: 'ready' }); send({ type: 'state', workspace: '验收流程', dirty: true, connected: true })
    assert.equal(state.canEdit.value, true)
    state.action('deploy', 'nodes'); assert.equal(sent.deployType, 'nodes'); assert.equal(state.deploying.value, true)
    send({ type: 'result', requestId: crypto.randomUUID(), status: 'SUCCEEDED', message: '旧结果' })
    assert.equal(state.deploying.value, true)
    send({ type: 'result', requestId: sent.requestId, status: 'SUCCEEDED', message: '真实部署成功' })
    assert.equal(state.deploying.value, false); assert.equal(state.deploymentState.value, '真实部署成功')
  } finally { app.unmount(); globalThis.window = previousWindow; globalThis.confirm = previousConfirm }
})
