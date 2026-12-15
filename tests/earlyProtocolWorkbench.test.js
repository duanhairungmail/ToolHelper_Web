import test from 'node:test'
import assert from 'node:assert/strict'
import * as Vue from 'vue'
import { createEarlyModbusMqttDraft, useEarlyModbusMqtt } from '../src/composables/useEarlyModbusMqtt.js'
import { useMqttModbusSession } from '../src/composables/useMqttModbusSession.js'
import { useEarlyProtocolWorkbench } from '../src/composables/useEarlyProtocolWorkbench.js'
import { useMeterIoWorkbench } from '../src/composables/useMeterIoWorkbench.js'
import { useMqttNavigation } from '../src/composables/useMqttNavigation.js'
import { previewFrame } from '../src/utils/earlyProtocolPreview.js'
import { IO_DOWN, IO_UP } from '../src/utils/simulatedIo.js'

async function mount(draft = createEarlyModbusMqttDraft()) {
  const calls = [], server = []
  const api = {
    capabilities: async () => ({ meter: { encodingProfile: 'firesys-legacy-v1' } }),
    list: async () => structuredClone(server), events: async () => ({ events: [], cursor: 0 }), heartbeat: async () => ({}),
    open: async body => {
      calls.push({ operation: 'open', body: structuredClone(body) })
      const session = { ...structuredClone(body), sessionId: body.gateway.key, state: 'RUNNING', version: 1, received: 3, published: 2 }
      server.push(session)
      return structuredClone(session)
    },
    profile: async (id, body) => {
      calls.push({ operation: 'profile', id, body: structuredClone(body) })
      const session = server.find(item => item.sessionId === id)
      assert.equal(body.expectedVersion, session.version)
      session.devices = structuredClone(body.devices)
      session.version++
      return structuredClone(session)
    },
    close: async id => { calls.push({ operation: 'close', id }); server.splice(server.findIndex(item => item.sessionId === id), 1) }
  }
  let editor, runtime, workbench
  const renderer = Vue.createRenderer({ createComment: () => ({}), insert() {}, remove() {}, parentNode() {}, nextSibling() {} })
  const app = renderer.createApp({ setup() {
    editor = useEarlyModbusMqtt(draft)
    runtime = useMqttModbusSession(editor, api)
    workbench = useEarlyProtocolWorkbench(editor, runtime)
    return () => null
  } })
  app.mount({})
  await new Promise(resolve => setImmediate(resolve))
  return { editor, runtime, workbench, calls, unmount: () => app.unmount() }
}

test('预览与 Java 编码样例相符：一基地址、线圈低位优先，非法范围不生成帧', () => {
  const device = createEarlyModbusMqttDraft().devices.value[0]
  device.inputRegisters[0] = 880
  assert.equal(previewFrame(device, 'input', 1, 1).response, '01 04 02 03 70 B8 24')
  device.holdingRegisters[38] = 2
  assert.match(previewFrame(device, 'holding', 39, 1).response, /^01 03 02 00 02 /)
  device.coils = [true, true, false, false, true, false, false, false, false, true]
  const coils = previewFrame(device, 'coils', 1, 10)
  assert.equal(coils.query, '01 01 00 01 00 0A ED CD')
  assert.match(coils.response, /^01 01 02 13 02 /)
  assert.equal(previewFrame(device, 'coils', 0, 1), null)
  assert.equal(previewFrame(device, 'holding', 39, 2), null)
  device.inputRegisters[1] = ''
  assert.equal(previewFrame(device, 'input', 1, 2), null)
})

test('跨页跟随电表和 I/O 网关，查看其他网关时编辑对象仍指向自己的绑定', async () => {
  const vm = await mount()
  const scope = Vue.effectScope()
  try {
    const { editor, runtime, workbench } = vm
    const early = Vue.ref(true)
    const lab = scope.run(() => useMeterIoWorkbench(editor, runtime))
    const nav = scope.run(() => useMqttNavigation(early, editor, lab, workbench))
    const detector = editor.activeGateway.value
    workbench.addGateway()
    const meter = editor.activeGateway.value
    editor.bindMeter('ac', meter.key)
    workbench.addGateway()
    const io = editor.activeGateway.value
    editor.bindIo(io.key)
    await Vue.nextTick()
    assert.equal(nav.otherPage.value, true)
    assert.equal(nav.routeGateway.value, detector)
    early.value = false
    await Vue.nextTick()
    assert.equal(nav.currentEntity.value, 'io')
    editor.selectedGatewayKey.value = meter.key
    await Vue.nextTick()
    assert.equal(nav.currentEntity.value, 'ac')
    nav.pickEntity('dc')
    assert.equal(nav.routeGateway.value, undefined)
    nav.followGateway(meter.key)
    assert.equal(nav.currentEntity.value, 'ac')
    editor.selectedGatewayKey.value = detector.key
    await Vue.nextTick()
    assert.equal(nav.routeGateway.value, meter)
    early.value = true
    await Vue.nextTick()
    assert.equal(nav.routeGateway.value, detector)
  } finally { scope.stop(); vm.unmount() }
})

test('ASCII 合并显示可编辑完整字符串，并能按组内地址检索，原始协议结构保持不变', async () => {
  const vm = await mount()
  try {
    const { editor: e, workbench: w } = vm
    assert.equal(e.registerRows.value.length, 63)
    assert.equal(w.displayRows.value.length, 25)
    assert.deepEqual(w.displayRows.value.filter(row => row.field).map(row => [row.name, row.count]), [
      ['序列号字符1-11', 11], ['硬件版本字符1-14', 14], ['软件版本字符1-16', 16]
    ])
    w.search.value = '0x002a'
    assert.equal(w.filteredRows.value.length, 1)
    const row = w.filteredRows.value[0]
    assert.equal(row.field, 'hardwareVersion')
    e.updateVersion(e.activeDevice.value, row.field, row.address, row.count, 'F2J1D4B3A12.16')
    assert.equal(w.groupedHex(row).split(' ').length, 14)
    assert.equal(e.activeDevice.value.inputRegisters.length, 63)
    w.setTab('holding')
    assert.equal(w.search.value, '')
    assert.equal(w.filteredRows.value.length, 39)
    w.setTab('coils')
    assert.equal(w.filteredRows.value.length, 10)
  } finally { vm.unmount() }
})

test('新增与复制网关仅操作配置，设备名称全局分配且保留原草稿', async () => {
  const draft = createEarlyModbusMqttDraft()
  draft.devices.value[0].name = '现场设备'
  draft.devices.value[0].inputRegisters[0] = 777
  const vm = await mount(draft)
  try {
    const { editor: e, workbench: w } = vm
    e.activeGateway.value.brokerUrl = 'tcp://127.0.0.1:1883'
    w.addGateway(true)
    assert.equal(e.devices.value.length, 1)
    assert.equal(e.activeGateway.value.name, '网关 2')
    assert.equal(e.activeGateway.value.brokerUrl, 'tcp://127.0.0.1:1883')
    w.addDevice()
    assert.equal(e.activeDevice.value.name, '1#极早期')
    w.addDevice(true)
    assert.equal(e.activeDevice.value.name, '2#极早期')
    assert.notEqual(e.devices.value[1].inputRegisters, e.devices.value[2].inputRegisters)
    assert.equal(e.devices.value[0].name, '现场设备')
    assert.equal(e.devices.value[0].inputRegisters[0], 777)
    w.chooseDevice(e.devices.value[0].id)
    assert.equal(e.selectedGatewayKey.value, e.devices.value[0].gatewayKey)
    assert.equal(e.activeDevice.value.name, '现场设备')
  } finally { vm.unmount() }
})

test('绑定遵循网关归属互斥与地址冲突规则，解除绑定保留寄存器', async () => {
  const vm = await mount()
  try {
    const { editor: e, workbench: w } = vm
    const first = e.activeDevice.value
    w.addGateway()
    const target = e.activeGateway.value.key
    w.addDevice()
    const second = e.activeDevice.value
    w.chooseDevice(first.id)
    w.openBinding(); w.bindingTarget.value = target; w.bind()
    assert.equal(first.gatewayKey, target)
    assert.equal(first.address, 2)
    assert.equal(second.address, 1)
    assert.equal(e.selectedGatewayKey.value, target)
    assert.equal(w.bindingOpen.value, false)
    first.inputRegisters[0] = 555
    w.unbind()
    assert.equal(first.gatewayKey, '')
    assert.equal(first.inputRegisters[0], 555)
    e.bindMeter('dc', target)
    w.chooseDevice(first.id)
    w.openBinding(); w.bindingTarget.value = target; w.bind()
    assert.equal(first.gatewayKey, '')
    assert.equal(w.compatible(target), false)
    assert.equal(w.deviceCount(target), 1)
  } finally { vm.unmount() }
})

test('真实会话应用使用设备绑定网关，预览不调用网络且不改变真实计数', async () => {
  const vm = await mount()
  try {
    const { editor: e, runtime: r, workbench: w, calls } = vm
    const firstGateway = e.activeGateway.value.key
    w.addGateway()
    const meterGateway = e.activeGateway.value.key
    e.bindMeter('dc', meterGateway)
    w.chooseDevice(e.devices.value[0].id)
    r.password.value = 'temporary-test-value'
    await w.toggleRun()
    assert.equal(calls[0].body.kind, 'early')
    assert.equal(calls[0].body.devices[0].inputRegisters.length, 63)
    assert.equal(r.password.value, '')
    assert.equal(w.dirty.value, false)
    e.activeDevice.value.inputRegisters[0] = 888
    // 顶部切到电表网关，编辑器仍可查看原设备；应用不能误投该电表网关。
    e.selectedGatewayKey.value = meterGateway
    assert.equal(e.activeDevice.value.gatewayKey, firstGateway)
    assert.equal(w.dirty.value, true)
    const count = calls.length
    w.preview()
    assert.equal(calls.length, count)
    assert.equal(e.previewCount.value, 1)
    assert.deepEqual(w.traffic.value, { received: 3, published: 2 })
    await w.apply()
    assert.equal(calls.at(-1).id, firstGateway)
    assert.equal(calls.at(-1).body.devices[0].inputRegisters[0], 888)
    assert.equal(w.version.value, 2)
    assert.equal(w.dirty.value, false)
    assert.equal(e.activeGateway.value.key, meterGateway)
  } finally { vm.unmount() }
})

test('状态未确认、忙碌或任一会话运行时锁定拓扑；停止后恢复编辑', async () => {
  const vm = await mount()
  try {
    const { editor: e, runtime: r, workbench: w, calls } = vm
    r.ready.value = false
    w.addGateway(); w.addDevice(); w.unbind()
    assert.equal(e.gateways.value.length, 1)
    assert.equal(e.devices.value.length, 1)
    assert.equal(w.canConnect.value, false)
    r.ready.value = true; r.busy.value = true
    w.removeDevice(); w.addGateway()
    await w.toggleRun()
    assert.equal(calls.length, 0)
    r.busy.value = false
    await w.toggleRun()
    w.addGateway(); w.addDevice(); w.unbind()
    assert.equal(e.gateways.value.length, 1)
    assert.equal(e.devices.value.length, 1)
    assert.equal(e.activeDevice.value.gatewayKey, e.activeGateway.value.key)
    assert.equal(w.locked.value, true)
    await w.toggleRun()
    assert.equal(w.locked.value, false)
    w.addGateway()
    assert.equal(e.gateways.value.length, 2)
  } finally { vm.unmount() }
})

test('共享 I/O 网关展示已实现的固定主题，此入口不建立 I/O 连接', async () => {
  const vm = await mount()
  try {
    const { editor: e, workbench: w, calls } = vm
    w.addGateway()
    assert.equal(e.bindIo(e.activeGateway.value.key), true)
    assert.deepEqual(w.topics.value, { sub: IO_DOWN, pub: IO_UP })
    assert.equal(w.canConnect.value, false)
    assert.equal(w.canAddDevice.value, false)
    await w.toggleRun()
    assert.equal(calls.length, 0)
    assert.equal(e.devices.value.length, 1)
  } finally { vm.unmount() }
})
