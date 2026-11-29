import test from 'node:test'
import assert from 'node:assert/strict'
import * as Vue from 'vue'
import { createEarlyModbusMqttDraft, useEarlyModbusMqtt } from '../src/composables/useEarlyModbusMqtt.js'
import { useMqttModbusSession } from '../src/composables/useMqttModbusSession.js'
import { useMeterIoWorkbench, bitmask } from '../src/composables/useMeterIoWorkbench.js'
import { METER_DOWN, METER_UP } from '../src/utils/simulatedMeter.js'
import { IO_DOWN, IO_UP, IO_PROFILE } from '../src/utils/simulatedIo.js'

async function mount(draft = createEarlyModbusMqttDraft(), options = {}) {
  const calls = [], server = options.server || []
  const api = {
    capabilities: async () => ({ meter: { encodingProfile: 'firesys-legacy-v1' }, ...(options.io ? { io: { compatibilityProfile: IO_PROFILE } } : {}) }),
    list: async () => structuredClone(server), events: async () => ({ events: [], cursor: 0 }), heartbeat: async () => ({}),
    open: async body => {
      calls.push({ operation: 'open', body: structuredClone(body) })
      const session = { ...body, sessionId: body.gateway.key, state: 'RUNNING', version: 1 }
      server.push(session)
      return structuredClone(session)
    },
    profile: async (id, body) => {
      calls.push({ operation: 'profile', body: structuredClone(body) })
      const session = server.find(s => s.sessionId === id)
      if (body.expectedVersion !== session.version) throw new Error('配置版本已变化，请加载运行值后重新编辑')
      if (body.io) session.io = structuredClone(body.io)
      else session.meters = body.meters
      session.version++
      return structuredClone(session)
    },
    close: async id => { calls.push({ operation: 'close' }); server.splice(server.findIndex(s => s.sessionId === id), 1) }
  }
  let editor, runtime, workbench
  const renderer = Vue.createRenderer({ createComment: () => ({}), insert() {}, remove() {}, parentNode() {}, nextSibling() {} })
  const app = renderer.createApp({ setup() {
    editor = useEarlyModbusMqtt(draft)
    runtime = useMqttModbusSession(editor, api)
    workbench = useMeterIoWorkbench(editor, runtime)
    return () => null
  } })
  app.mount({})
  await new Promise(resolve => setImmediate(resolve))
  return { editor, runtime, workbench, calls, server, unmount: () => app.unmount() }
}

test('正式工作台新增和复制只复制网关配置，电表替换绑定保留探测器草稿', async () => {
  const vm = await mount()
  try {
    const { editor: e, workbench: w } = vm
    const original = e.activeGateway.value, device = e.devices.value[0]
    original.brokerUrl = 'tcp://127.0.0.1:21883'; original.clientId = 'original-client'
    device.inputRegisters[0] = 777
    w.addGateway(true)
    assert.equal(e.devices.value.length, 1)
    assert.equal(e.activeGateway.value.brokerUrl, original.brokerUrl)
    assert.equal(e.activeGateway.value.clientId, '')
    assert.equal(w.deviceCount(e.activeGateway.value.key), 0)
    w.bindingTarget.value = original.key; w.bind()
    assert.equal(device.gatewayKey, '')
    assert.equal(device.inputRegisters[0], 777)
    w.chooseMeter('ac'); w.bindingTarget.value = original.key; w.bind()
    assert.equal(w.deviceCount(original.key), 2)
    assert.deepEqual(w.topics.value, { sub: METER_DOWN, pub: METER_UP, example: false })
  } finally { vm.unmount() }
})

test('电表走真实运行器，精确字符串应用到绑定网关而非顶部正在查看的网关', async () => {
  const vm = await mount()
  try {
    const { editor: e, runtime: r, workbench: w, calls } = vm
    w.addGateway(); const spare = e.activeGateway.value.key
    w.bindingTarget.value = spare; w.bind()
    e.activeGateway.value.brokerUrl = 'tcp://127.0.0.1:21883'
    r.password.value = 'test-secret'
    await w.toggleRun()
    assert.equal(calls[0].body.kind, 'meter')
    assert.equal(calls[0].body.gateway.downTopic, METER_DOWN)
    assert.equal(calls[0].body.devices.length, 0)
    assert.equal(r.password.value, '')
    e.selectedGatewayKey.value = e.gateways.value[0].key
    e.meters.value.dc.fields.find(f => f.key === 'voltage').value = '351.2'
    assert.equal(w.dirty.value, true)
    await w.apply()
    assert.equal(calls[1].body.meters[0].measurements.voltage, '351.2')
    assert.equal(w.boundSession.value.version, 2)
    assert.equal(w.dirty.value, false)
    w.switchTab('io'); await w.apply()
    assert.equal(calls.length, 2)
    e.selectedGatewayKey.value = spare
    await w.toggleRun()
    assert.equal(calls.at(-1).operation, 'close')
  } finally { vm.unmount() }
})

test('I/O 固定 FE 预览与草稿控制正确，能力缺失禁止连接', async () => {
  const vm = await mount()
  try {
    const { editor: e, runtime: r, workbench: w, calls } = vm
    await w.toggleRun() // 当前仍是探测器网关，不可由新入口打开。
    assert.equal(calls.length, 0)
    w.switchTab('io'); w.addGateway()
    w.bindingTarget.value = e.activeGateway.value.key; w.bind()
    assert.deepEqual(w.topics.value, { sub: IO_DOWN, pub: IO_UP, example: false })
    w.io.value.inputs = [true, false, false, false]
    assert.equal(w.frame.value.request, 'FE 01 00 00 00 04 29 C6')
    w.ioPreviewMode.value = 'inputs'
    assert.equal(w.frame.value.request, 'FE 02 00 00 00 04 6D C6')
    assert.equal(w.frame.value.response, 'FE 02 01 01 50 5C')
    w.control()
    assert.equal(w.io.value.outputs[0], true)
    assert.equal(bitmask(w.io.value.inputs), 1) // 输出控制不自动联动输入。
    assert.equal(w.frame.value.request, 'FE 05 00 00 FF 00 98 35')
    assert.equal(w.frame.value.response, w.frame.value.request)
    await w.toggleRun(); await r.connect()
    assert.equal(calls.length, 0)
    assert.match(r.error.value, /后端未声明支持 I\/O/)
    w.io.value.address = 248; w.commandChannel.value = '1'; w.control()
    assert.equal(w.io.value.outputs[1], false)
    assert.match(w.validationError.value, /254/)
  } finally { vm.unmount() }
})

test('I/O 网关不接受电表或探测器绑定；复制不复制绑定，移除清理关联并保留草稿', async () => {
  const vm = await mount()
  try {
    const { editor: e, workbench: w } = vm
    assert.equal(e.bindIo(e.activeGateway.value.key), false)
    w.switchTab('io'); w.addGateway()
    const ioGateway = e.activeGateway.value
    w.bindingTarget.value = ioGateway.key; w.bind()
    assert.equal(e.bindMeter('dc', ioGateway.key), false)
    const detector = e.devices.value[0], previous = detector.gatewayKey
    e.bindDevice(detector, ioGateway.key)
    assert.equal(detector.gatewayKey, previous)
    e.addDevice(); assert.equal(e.devices.value.length, 1)
    w.io.value.outputs[2] = true
    w.addGateway(true)
    assert.equal(e.gatewayIoCount(e.activeGateway.value.key), 0)
    e.selectedGatewayKey.value = ioGateway.key; w.removeGateway()
    assert.equal(w.io.value.gatewayKey, '')
    assert.equal(w.io.value.outputs[2], true)
    assert.equal(e.gateways.value.some(g => g.key === ioGateway.key), false)
  } finally { vm.unmount() }
})

test('I/O 与电表草稿跨挂载保留，非法电表精度阻止提交；运行期间锁定拓扑', async () => {
  const draft = createEarlyModbusMqttDraft()
  let vm = await mount(draft)
  vm.workbench.io.value.inputs[1] = true
  vm.editor.meters.value.dc.fields[0].value = '351.2'
  vm.unmount()
  vm = await mount(draft)
  try {
    const { editor: e, workbench: w, calls } = vm
    assert.equal(w.io.value.inputs[1], true)
    assert.equal(w.activeMeter.value.fields[0].value, '351.2')
    w.addGateway(); w.bindingTarget.value = e.activeGateway.value.key; w.bind()
    e.activeGateway.value.brokerUrl = 'tcp://127.0.0.1:21883'; await w.toggleRun()
    w.activeMeter.value.fields[0].value = '351.21'; await w.apply()
    assert.equal(calls.length, 1)
    assert.match(w.validationError.value, /精度/)
    const count = e.gateways.value.length
    w.addGateway(); w.removeGateway(); w.unbind()
    assert.equal(e.gateways.value.length, count)
    assert.equal(w.boundGateway.value.key, e.activeGateway.value.key)
  } finally { vm.unmount() }
})


test('I/O 真实连接、干净草稿同步与脏草稿版本冲突，跨挂载保留基线', async () => {
  const draft = createEarlyModbusMqttDraft()
  let vm = await mount(draft, { io: true })
  try {
    let { editor: e, workbench: w, runtime: r } = vm
    w.switchTab('io'); w.addGateway(); w.bindingTarget.value = e.activeGateway.value.key; w.bind()
    e.activeGateway.value.brokerUrl = 'tcp://127.0.0.1:21883'
    await w.toggleRun()
    assert.equal(vm.calls[0].body.kind, 'io')
    assert.equal(vm.calls[0].body.io.address, 254)
    assert.deepEqual(vm.calls[0].body.devices, [])
    assert.equal(w.dirty.value, false)
    const server = vm.server
    server[0].io.outputs[0] = true; server[0].version++
    await r.refresh()
    assert.equal(w.io.value.outputs[0], true)
    assert.equal(w.dirty.value, false)
    w.io.value.inputs[2] = true
    server[0].io.outputs[1] = true; server[0].version++
    await r.refresh()
    assert.equal(w.io.value.outputs[1], false)
    assert.equal(r.ioExternalUpdate.value, true)
    await w.apply()
    assert.equal(vm.calls.at(-1).body.expectedVersion, 2)
    assert.match(r.error.value, /版本已变化/)
    assert.equal(w.io.value.inputs[2], true)
    vm.unmount(); vm = await mount(draft, { io: true, server })
    ;({ editor: e, workbench: w, runtime: r } = vm)
    w.switchTab('io')
    assert.equal(w.io.value.inputs[2], true)
    assert.equal(r.ioExternalUpdate.value, true)
    assert.equal(e.ioBaseline.value.version, 2)
    r.loadIoRunning()
    assert.equal(w.io.value.outputs[1], true)
    assert.equal(w.io.value.inputs[2], false)
    assert.equal(r.ioExternalUpdate.value, false)
    w.io.value.inputs[3] = true; await w.apply()
    assert.equal(vm.calls.at(-1).body.expectedVersion, 3)
    assert.equal(w.boundSession.value.version, 4)
    assert.equal(w.dirty.value, false)
    await w.toggleRun(); assert.equal(vm.calls.at(-1).operation, 'close')
  } finally { vm.unmount() }
})

test('I/O 首次恢复以运行态补齐绑定，不覆盖探测器主题草稿', async () => {
  const draft = createEarlyModbusMqttDraft()
  const key = draft.gateways.value[0].key
  const original = draft.gateways.value[0].downTopic
  const server = [{ sessionId: 'restored-io', kind: 'io', state: 'RUNNING', version: 7,
    gateway: { ...draft.gateways.value[0], downTopic: IO_DOWN, upTopic: IO_UP }, devices: [], meters: [],
    io: { id: 'io-1', gatewayKey: key, model: 'JY-DAM0404', compatibilityProfile: IO_PROFILE, address: 254, inputs: [false,true,false,false], outputs: [true,false,false,true] } }]
  const vm = await mount(draft, { io: true, server })
  try {
    vm.workbench.switchTab('io')
    assert.equal(vm.workbench.boundSession.value.version, 7)
    assert.equal(vm.editor.ioDraft.value.gatewayKey, key)
    assert.equal(vm.editor.devices.value[0].gatewayKey, '')
    assert.equal(vm.editor.gateways.value[0].downTopic, original)
    assert.equal(vm.workbench.dirty.value, false)
  } finally { vm.unmount() }
})
