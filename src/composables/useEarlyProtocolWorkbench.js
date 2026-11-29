import { computed, ref, watch } from 'vue'
import { IO_DOWN, IO_UP } from '../utils/simulatedIo.js'

const ASCII_FIELDS = [
  { address: 0x17, count: 11, field: 'serialNumber', name: '序列号字符1-11' },
  { address: 0x22, count: 14, field: 'hardwareVersion', name: '硬件版本字符1-14' },
  { address: 0x30, count: 16, field: 'softwareVersion', name: '软件版本字符1-16' }
]
export const registerAddress = value => `0x${value.toString(16).padStart(4, '0').toUpperCase()}`
export const registerHex = value => Number(value || 0).toString(16).padStart(4, '0').toUpperCase()
const signature = device => JSON.stringify([device.inputRegisters, device.holdingRegisters, device.coils])

// 仅适配工作台交互，协议编码、共享草稿和真实 MQTT 会话沿用原实现。
export function useEarlyProtocolWorkbench(editor, runtime) {
  const expanded = ref(false), bindingOpen = ref(false), bindingTarget = ref('')
  const search = ref(''), section = ref('all')
  const locked = runtime.topologyLocked
  const { devices, gateways, activeDevice, activeGateway, dataTab } = editor
  const displayName = gateway => gateway.name.replace(/\s+/g, '')
  const namedGateway = key => {
    const gateway = gateways.value.find(item => item.key === key)
    return gateway ? displayName(gateway) : '未绑定网关'
  }
  const boundName = computed(() => namedGateway(activeDevice.value?.gatewayKey))
  const deviceCount = key => editor.gatewayDeviceCount(key) + editor.gatewayMeterCount(key) + editor.gatewayIoCount(key)
  const compatible = key => !editor.gatewayMeterCount(key) && !editor.gatewayIoCount(key)
  const canAddDevice = computed(() => !locked.value && compatible(activeGateway.value.key) && editor.gatewayDevices.value.length < 247)
  const topics = computed(() => editor.gatewayIoCount(activeGateway.value.key)
    ? { sub: IO_DOWN, pub: IO_UP } : { sub: editor.downTopic.value, pub: editor.upTopic.value })
  const deviceSession = computed(() => runtime.sessions.value.find(session => session.kind === 'early' && session.gateway.key === activeDevice.value?.gatewayKey))
  const version = computed(() => deviceSession.value?.version || 0)
  const dirty = computed(() => {
    if (!activeDevice.value || !deviceSession.value) return false
    const applied = deviceSession.value.devices.find(device => device.id === activeDevice.value.id)
    return !applied || signature(activeDevice.value) !== signature(applied)
  })
  const canApply = computed(() => runtime.ready.value && !runtime.busy.value && deviceSession.value?.state === 'RUNNING')
  const canConnect = computed(() => runtime.ready.value && !runtime.busy.value && !runtime.active.value
    && !editor.gatewayIoCount(activeGateway.value.key)
    && (editor.gatewayMeterCount(activeGateway.value.key) ? runtime.meterSupported.value : editor.gatewayDevices.value.length > 0))
  const traffic = computed(() => runtime.sessions.value.filter(session => session.kind === 'early').reduce((total, session) => ({
    received: total.received + (session.received || 0), published: total.published + (session.published || 0)
  }), { received: 0, published: 0 }))

  // ASCII 连续地址合并成一行；搜索仍覆盖组内每个地址，底层数组长度不变。
  const displayRows = computed(() => editor.registerRows.value.flatMap(row => {
    if (dataTab.value !== 'input') return [row]
    const group = ASCII_FIELDS.find(item => row.address >= item.address && row.address < item.address + item.count)
    if (!group) return [row]
    return row.address === group.address ? [{ ...row, ...group, endAddress: group.address + group.count - 1 }] : []
  }))
  const filteredRows = computed(() => displayRows.value.filter(row => {
    const matchesSection = dataTab.value !== 'input' || section.value === 'all'
      || (section.value === 'status' ? row.address <= 17 : row.address >= 18)
    const addresses = Array.from({ length: row.count || 1 }, (_, index) => registerAddress(row.address + index)).join(' ')
    return matchesSection && (!search.value || `${row.name} ${addresses}`.toLowerCase().includes(search.value.toLowerCase()))
  }))
  const selectedRegisters = computed(() => activeDevice.value?.[dataTab.value === 'input' ? 'inputRegisters' : 'holdingRegisters'])
  const groupedHex = row => activeDevice.value.inputRegisters.slice(row.address - 1, row.endAddress).map(registerHex).join(' ')

  function log(kind, message) {
    editor.logs.value.unshift({ time: new Date().toLocaleTimeString('zh-CN', { hour12: false }), kind, message })
    editor.logs.value = editor.logs.value.slice(0, 30)
  }
  function chooseDevice(id) {
    const device = devices.value.find(item => item.id === id)
    if (!device) return
    if (device.gatewayKey) editor.selectedGatewayKey.value = device.gatewayKey
    editor.selectedDeviceId.value = id
  }
  function addDevice(copy = false) {
    if (!canAddDevice.value) return
    const previous = new Set(devices.value.map(device => device.id))
    editor.addDevice(copy)
    const created = devices.value.find(device => !previous.has(device.id))
    if (!created) return
    const names = new Set(devices.value.filter(device => device.id !== created.id).map(device => device.name))
    let number = 1
    while (names.has(`${number}#极早期`)) number++
    created.name = `${number}#极早期`
  }
  function addGateway(copy = false) {
    if (locked.value || gateways.value.length >= 8) return
    editor.addGateway(copy, false)
    const names = new Set(gateways.value.filter(gateway => gateway.key !== activeGateway.value.key).map(displayName))
    let number = 1
    while (names.has(`网关${number}`)) number++
    activeGateway.value.name = `网关 ${number}`
  }
  function removeGateway() { if (!locked.value) editor.removeGateway(activeGateway.value) }
  function removeDevice() { if (!locked.value && activeDevice.value) editor.removeDevice(activeDevice.value) }
  function openBinding() {
    if (locked.value || !activeDevice.value) return
    bindingTarget.value = activeDevice.value.gatewayKey || gateways.value.find(gateway => compatible(gateway.key))?.key || ''
    bindingOpen.value = true
  }
  function bind() {
    if (locked.value || !activeDevice.value || !bindingTarget.value || !compatible(bindingTarget.value)) return
    editor.bindDevice(activeDevice.value, bindingTarget.value)
    // 满容量时保留选择区，便于改选另一个网关。
    if (activeDevice.value.gatewayKey === bindingTarget.value) bindingOpen.value = false
  }
  function unbind() {
    if (locked.value || !activeDevice.value) return
    activeDevice.value.gatewayKey = ''
    bindingOpen.value = false
    log('绑定', `${activeDevice.value.name} 已解除网关绑定，设备数据保留。`)
  }
  async function toggleRun() {
    if (runtime.busy.value) return
    if (runtime.active.value) await runtime.stop()
    else if (canConnect.value) await runtime.connect()
  }
  async function apply() {
    // 应用到设备实际绑定的会话，不能使用顶部正在查看的其他网关。
    if (canApply.value) await runtime.applyProfile(activeDevice.value.gatewayKey)
  }
  function preview() {
    if (!activeDevice.value) return
    editor.previewCount.value++
    editor.lastPreview.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
    log('预览', `${activeDevice.value.name} → ${boundName.value} · ${editor.responseFrame.value} · 本地预览，未发送。`)
  }
  function setTab(tab) { dataTab.value = tab; search.value = ''; section.value = 'all' }
  watch([() => activeDevice.value?.id, editor.selectedGatewayKey, locked], () => { bindingOpen.value = false })
  return { expanded, bindingOpen, bindingTarget, search, section, locked, displayName, namedGateway, boundName,
    deviceCount, compatible, canAddDevice, topics, deviceSession, version, dirty, canApply, canConnect, traffic,
    displayRows, filteredRows, selectedRegisters, groupedHex, chooseDevice, addDevice, addGateway, removeDevice,
    removeGateway, openBinding, bind, unbind, toggleRun, apply, preview, setTab }
}
