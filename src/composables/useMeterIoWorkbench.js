import { computed, ref, watch } from 'vue'
import { meterResponse, METER_DOWN, METER_UP } from '../utils/simulatedMeter.js'
import { ioPayload, ioPreview, IO_DOWN, IO_UP } from '../utils/simulatedIo.js'

export const bitmask = values => values.reduce((mask, value, index) => mask | (value ? 1 << index : 0), 0)
export const hexByte = value => value.toString(16).padStart(2, '0').toUpperCase()

// 页面操作适配既有共享草稿和真实会话；I/O 编辑先修改草稿，通过应用提交运行状态。
export function useMeterIoWorkbench(editor, runtime) {
  const tab = ref('meter'), selectedMeter = ref('dc'), showConfig = ref(true)
  const bindingOpen = ref(false), bindingTarget = ref('')
  const commandChannel = ref('0'), commandValue = ref('on')
  const io = editor.ioDraft, meters = editor.meters, gateways = editor.gateways
  const gateway = editor.activeGateway, selectedGateway = editor.selectedGatewayKey
  const bindings = computed(() => ({ ...editor.meterGatewayKeys.value, io: io.value.gatewayKey }))
  const entity = computed(() => tab.value === 'io' ? 'io' : selectedMeter.value)
  const activeMeter = computed(() => meters.value[selectedMeter.value])
  const boundGateway = computed(() => gateways.value.find(g => g.key === bindings.value[entity.value]))
  const boundSession = computed(() => runtime.sessions.value.find(s => s.kind === (tab.value === 'io' ? 'io' : 'meter') && s.gateway.key === boundGateway.value?.key))
  const dirty = computed(() => !!boundSession.value && (tab.value === 'io' ? runtime.ioDirty(boundGateway.value.key) : runtime.meterDirty(boundGateway.value.key)))
  const locked = runtime.topologyLocked
  const gatewayType = key => editor.gatewayIoCount(key) ? 'io' : editor.gatewayMeterCount(key) ? 'meter' : editor.gatewayDeviceCount(key) ? 'early' : ''
  const deviceCount = key => editor.gatewayDeviceCount(key) + editor.gatewayMeterCount(key) + editor.gatewayIoCount(key)
  const topics = computed(() => gatewayType(gateway.value.key) === 'meter'
    ? { sub: METER_DOWN, pub: METER_UP, example: false }
    : gatewayType(gateway.value.key) === 'io' ? { sub: IO_DOWN, pub: IO_UP, example: false }
      : { sub: editor.downTopic.value, pub: editor.upTopic.value, example: false })
  const ioError = computed(() => { try { ioPayload(io.value); return '' } catch (error) { return error.message } })
  const validationError = computed(() => {
    if (tab.value === 'io') return ioError.value
    try { meterResponse(selectedMeter.value, activeMeter.value); return '' }
    catch (error) { return error.message }
  })
  const ioPreviewMode = ref('outputs')
  // 预览始终反映草稿，不伪装成实际网络应答或增加服务端收发计数。
  const frame = computed(() => {
    if (validationError.value) return { label: '草稿无效', request: '—', response: '—', source: '请修正数据' }
    if (tab.value === 'meter') return { label: `${activeMeter.value.model} · 从站 ${activeMeter.value.address} · FC 03`, request: activeMeter.value.query,
      response: meterResponse(selectedMeter.value, activeMeter.value), source: '本地草稿 · 实际应答以运行版本为准' }
    return { ...ioPreview(io.value, ioPreviewMode.value, Number(commandChannel.value), commandValue.value === 'on'), source: 'I/O 本地草稿预览 · 实际应答以运行值为准' }
  })
  function log(kind, message) {
    editor.logs.value.unshift({ time: new Date().toLocaleTimeString('zh-CN', { hour12: false }), kind, message })
    editor.logs.value = editor.logs.value.slice(0, 30)
  }
  function followBinding() {
    bindingOpen.value = false
    if (boundGateway.value) selectedGateway.value = boundGateway.value.key
  }
  function switchTab(value) { tab.value = value; followBinding() }
  function chooseMeter(type) { selectedMeter.value = type; followBinding() }
  // 电表沿用原先的替换探测器绑定规则；I/O 需使用空网关。
  const compatible = key => tab.value === 'meter' ? !editor.gatewayIoCount(key)
    : !editor.gatewayMeterCount(key) && !editor.gatewayDeviceCount(key)
  function openBinding() {
    if (locked.value) return
    bindingTarget.value = boundGateway.value?.key || gateways.value.find(g => compatible(g.key))?.key || ''
    bindingOpen.value = true
  }
  function bind() {
    if (locked.value || !bindingTarget.value || !compatible(bindingTarget.value)) return
    const bound = tab.value === 'meter' ? editor.bindMeter(selectedMeter.value, bindingTarget.value) : editor.bindIo(bindingTarget.value)
    if (bound) followBinding()
  }
  function unbind() {
    if (locked.value) return
    if (tab.value === 'meter') editor.bindMeter(selectedMeter.value, '')
    else editor.bindIo('')
    bindingOpen.value = false
  }
  function addGateway(copy = false) {
    if (!locked.value && gateways.value.length < 8) editor.addGateway(copy, false)
  }
  function removeGateway() { if (!locked.value) editor.removeGateway(gateway.value) }
  async function toggleRun() {
    if (runtime.busy.value) return
    // 此入口只打开电表或 I/O 会话，避免落入探测器分支。
    if (['meter', 'io'].includes(runtime.active.value?.kind)) await runtime.stop()
    else if ((editor.gatewayMeterCount(gateway.value.key) || editor.gatewayIoCount(gateway.value.key)) && !runtime.active.value) await runtime.connect()
  }
  async function apply() {
    if (validationError.value || boundSession.value?.state !== 'RUNNING' || !(tab.value === 'io' ? runtime.ioSupported.value : runtime.meterSupported.value) || runtime.busy.value) return
    await runtime.applyProfile(boundGateway.value.key)
  }
  function preview() {
    if (!validationError.value) log('预览', `${frame.value.label} · ${frame.value.response} · 本地预览，未发送。`)
  }
  function control() {
    if (ioError.value) return
    const channel = Number(commandChannel.value)
    if (!Number.isInteger(channel) || channel < 0 || channel > 3 || !['on', 'off'].includes(commandValue.value)) return
    const on = commandValue.value === 'on'
    io.value.outputs[channel] = on
    ioPreviewMode.value = 'single'
    log('草稿', `OUT${channel + 1} → ${on ? '闭合' : '断开'} · 尚未应用到运行状态。`)
  }
  function allInputs(value) { io.value.inputs = Array(4).fill(value) }
  watch(locked, value => { if (value) bindingOpen.value = false })
  watch(selectedGateway, () => { bindingOpen.value = false })
  return { ioPreviewMode, tab, selectedMeter, showConfig, bindingOpen, bindingTarget, commandChannel, commandValue, io, meters, gateways, gateway,
    selectedGateway, bindings, activeMeter, boundGateway, boundSession, dirty, locked, topics, ioError, validationError, frame,
    gatewayType, deviceCount, compatible, switchTab, chooseMeter, openBinding, bind, unbind, addGateway, removeGateway, toggleRun, apply, preview, control, allInputs }
}
