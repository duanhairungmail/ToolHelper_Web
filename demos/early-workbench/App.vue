<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { createEarlyModbusMqttDraft, useEarlyModbusMqtt } from '../../src/composables/useEarlyModbusMqtt.js'

// 使用独立草稿复用现有协议字段和 CRC 预览；不挂载 MQTT/API 运行器。
const draft = createEarlyModbusMqttDraft()
const editor = useEarlyModbusMqtt(draft)
const { gateways, devices, selectedGatewayKey, selectedDeviceId, activeGateway, activeDevice,
  gatewayDevices, deviceGateway, deviceDownTopic, deviceUpTopic, dataTab, registerRows,
  selectedTemplate, templates, deviceAlarm, deviceSeverityClass, faultSummary, temperature,
  faultOptions, isFaultSelected, updateFault, fieldOptions, numberRange,
  updateVersion, queryFrame, responseFrame, downTopic, upTopic, logs,
  addGateway: createGateway, addDevice: createDevice, removeDevice, removeGateway: deleteGateway,
  selectGateway, bindDevice, updateAddress, setTemplate, gatewayDeviceCount } = editor

activeGateway.value.brokerUrl = 'tcp://192.168.31.126:1883'
createDevice()
createGateway(false, false)
activeGateway.value.brokerUrl = 'tcp://192.168.31.126:1883'
createDevice()
devices.value.forEach((device, index) => { device.name = `${index + 1}#极早期` })
selectGateway(gateways.value[0])
logs.value = [{ time: new Date().toLocaleTimeString('zh-CN', { hour12: false }), kind: '系统', message: '工作台已就绪 · 2 个网关 / 3 台设备，所有操作仅用于本地演示。' }]

const expanded = ref(false), bindingOpen = ref(false), bindingTarget = ref('')
const search = ref(''), section = ref('all'), notice = ref('')
const demoSessions = ref({}), baselines = ref({}), previewCount = ref(0)
const currentSession = computed(() => demoSessions.value[selectedGatewayKey.value])
const deviceSession = computed(() => demoSessions.value[activeDevice.value?.gatewayKey])
const anyRunning = computed(() => Object.keys(demoSessions.value).length > 0)
const version = computed(() => deviceSession.value?.version || 0)
const serialise = device => JSON.stringify({ input: device.inputRegisters, holding: device.holdingRegisters, coils: device.coils })
const dirty = computed(() => !!activeDevice.value && (!baselines.value[activeDevice.value.id] || serialise(activeDevice.value) !== baselines.value[activeDevice.value.id]))
const asciiFields = [
  { address: 0x17, count: 11, field: 'serialNumber', name: '序列号字符1-11' },
  { address: 0x22, count: 14, field: 'hardwareVersion', name: '硬件版本字符1-14' },
  { address: 0x30, count: 16, field: 'softwareVersion', name: '软件版本字符1-16' }
]
// 合并展示连续 ASCII 字段；编辑仍写回原来的逐字符寄存器，不改变协议布局。
const displayRows = computed(() => registerRows.value.flatMap(row => {
  if (dataTab.value !== 'input') return [row]
  const group = asciiFields.find(item => row.address >= item.address && row.address < item.address + item.count)
  if (!group) return [row]
  return row.address === group.address ? [{ ...row, ...group, endAddress: group.address + group.count - 1 }] : []
}))
const filteredRows = computed(() => displayRows.value.filter(row => {
  const matchesSection = dataTab.value !== 'input' || section.value === 'all' || (section.value === 'status' ? row.address <= 17 : row.address >= 18)
  const addresses = Array.from({ length: row.count || 1 }, (_, index) => address(row.address + index)).join(' ')
  return matchesSection && (!search.value || `${row.name} ${addresses}`.toLowerCase().includes(search.value.toLowerCase()))
}))
const faultMenu = ref(null), faultOpen = ref(false), faultPosition = ref({})
const selectedRegisters = computed(() => activeDevice.value?.[dataTab.value === 'input' ? 'inputRegisters' : 'holdingRegisters'])
const namedGateway = key => gateways.value.find(g => g.key === key)?.name.replace(/\s+/g, '') || '未绑定'
const displayName = gateway => gateway.name.replace(/\s+/g, '')
const address = value => `0x${value.toString(16).padStart(4, '0').toUpperCase()}`
const hex = value => Number(value || 0).toString(16).padStart(4, '0').toUpperCase()
const boundName = computed(() => deviceGateway.value ? displayName(deviceGateway.value) : '未绑定网关')

function groupedHex(row) {
  return activeDevice.value.inputRegisters.slice(row.address - 1, row.endAddress).map(hex).join(' ')
}
function positionFaultMenu(event) {
  const rect = event.currentTarget.getBoundingClientRect()
  const margin = 12, gap = 4, preferredHeight = 300
  const width = Math.min(Math.max(rect.width, 230), window.innerWidth - margin * 2)
  const below = window.innerHeight - rect.bottom - margin - gap
  const above = rect.top - margin - gap
  const openAbove = below < preferredHeight && above > below
  const height = Math.min(preferredHeight, openAbove ? above : below)
  faultPosition.value = {
    width: `${width}px`, maxHeight: `${Math.max(0, height)}px`,
    left: `${Math.max(margin, Math.min(rect.left, window.innerWidth - margin - width))}px`,
    top: `${openAbove ? rect.top - gap - height : rect.bottom + gap}px`
  }
}
function closeFaultMenu(event) {
  // 选项自身可滚动；滚动外层卡片或页面时收起，避免浮层与触发按钮错位。
  if (event?.type === 'scroll' && faultMenu.value?.contains(event.target)) return
  if (faultMenu.value?.matches(':popover-open')) faultMenu.value.hidePopover()
}
onMounted(() => {
  window.addEventListener('scroll', closeFaultMenu, true)
  window.addEventListener('resize', closeFaultMenu)
})
onBeforeUnmount(() => {
  closeFaultMenu()
  window.removeEventListener('scroll', closeFaultMenu, true)
  window.removeEventListener('resize', closeFaultMenu)
})
watch([() => activeDevice.value?.id, dataTab, search, section], () => closeFaultMenu())

function log(kind, message) {
  logs.value.unshift({ time: new Date().toLocaleTimeString('zh-CN', { hour12: false }), kind, message })
  logs.value = logs.value.slice(0, 30)
}
function chooseDevice(id) {
  const device = devices.value.find(d => d.id === id)
  if (!device) return
  if (device.gatewayKey) selectedGatewayKey.value = device.gatewayKey
  selectedDeviceId.value = id
  notice.value = ''
}
function addDevice(copy = false) {
  if (anyRunning.value) return
  createDevice(copy)
  const used = new Set(devices.value.filter(d => d.id !== activeDevice.value.id).map(d => d.name))
  let number = 1
  while (used.has(`${number}#极早期`)) number++
  activeDevice.value.name = `${number}#极早期`
}
function addGateway(copy = false) {
  if (anyRunning.value || gateways.value.length >= 8) return
  createGateway(copy, false)
  const used = new Set(gateways.value.filter(g => g.key !== activeGateway.value.key).map(g => displayName(g)))
  let number = 1
  while (used.has('网关' + number)) number++
  activeGateway.value.name = '网关 ' + number
  bindingOpen.value = false
}
function openBinding() {
  bindingTarget.value = activeDevice.value.gatewayKey || selectedGatewayKey.value
  bindingOpen.value = !bindingOpen.value
}
function bind() {
  bindDevice(activeDevice.value, bindingTarget.value)
  bindingOpen.value = false
}
function unbind() {
  activeDevice.value.gatewayKey = ''
  log('绑定', `${activeDevice.value.name} 已解除网关绑定，设备数据保留。`)
}
function toggleDemo() {
  const key = selectedGatewayKey.value
  if (currentSession.value) {
    delete demoSessions.value[key]
    log('演示', `${displayName(activeGateway.value)} 演示会话已停止。`)
    return
  }
  if (!gatewayDevices.value.length) { notice.value = '请先为当前网关绑定至少一台设备。'; return }
  demoSessions.value[key] = { version: 1 }
  gatewayDevices.value.forEach(device => { baselines.value[device.id] = serialise(device) })
  notice.value = ''
  log('演示', `${displayName(activeGateway.value)} 演示会话已开始，未连接 MQTT Broker。`)
}
function apply() {
  if (!deviceSession.value) { notice.value = '先点击顶部“开始演示”，即可体验数据应用流程。'; return }
  const key = activeDevice.value.gatewayKey
  devices.value.filter(d => d.gatewayKey === key).forEach(device => { baselines.value[device.id] = serialise(device) })
  demoSessions.value[key].version++
  notice.value = ''
  log('应用', `${boundName.value} 的设备草稿已应用到演示版本 v${demoSessions.value[key].version}，未发送网络消息。`)
}
function preview() {
  previewCount.value++
  log('预览', `${activeDevice.value.name} → ${boundName.value} · FC04 查询应答预览，未发送。`)
}
function setTab(tab) { dataTab.value = tab; search.value = ''; section.value = 'all' }
watch(() => activeDevice.value?.id, () => { bindingOpen.value = false })
</script>

<template>
  <div class="demo-shell">
    <aside class="sidebar">
      <div class="brand"><span class="brand-icon">T</span><div>ToolHelper<small>设备调试工作台</small></div></div>
      <div class="nav-section">工作空间 <span>WORKSPACE</span></div>
      <div class="nav-caption"><span>▦</span> MQTT 测试工具 <i>⌄</i></div>
      <a class="nav-item selected" href="#workbench"><span>⌁</span>极早期协议模拟<i></i></a>
      <div class="nav-context"><small>当前工作台</small><strong>协议设备模拟</strong><p>将设备状态、网关路由与报文预览放在同一个工作空间。</p><div><span class="dot"></span>本地交互 Demo</div></div>
      <div class="sidebar-bottom"><span class="avatar">TH</span><div>ToolHelper Web<small>设备实验室 · 本地工作区</small></div></div>
    </aside>
    <div class="app-body">
      <header class="app-topbar"><span class="breadcrumb"><span>MQTT 测试工具</span><i>/</i> 极早期协议模拟</span><span class="demo-badge"><i></i>界面预览 DEMO</span></header>
      <main id="workbench" class="early-demo">
        <div class="page-title"><div><div class="eyebrow">DEVICE SIMULATOR / EARLY MODBUS</div><h1>极早期协议模拟<span>工作台</span></h1><p>从一台设备的状态，到一组网关的数据，让每条报文都有迹可循。</p></div><div class="page-metrics"><span><strong>{{ String(devices.length).padStart(2, '0') }}</strong>模拟设备</span><i></i><span><strong>{{ String(gateways.length).padStart(2, '0') }}</strong>MQTT 网关</span></div></div>
        <div class="demo-notice"><span class="info-icon">i</span><span>这是独立界面 Demo。可以添加设备、切换网关、修改数据和预览报文；演示会话仅在本地运行。</span><span class="notice-label">LOCAL PREVIEW</span></div>

        <section class="card gateway-card">
          <header class="card-header"><div class="card-title"><span class="icon-box blue">⇄</span><div><h2>MQTT 连接配置</h2><p>{{ gatewayDevices.length }} 台设备绑定当前网关 · {{ Object.keys(demoSessions).length }} 个演示会话</p></div></div><div class="header-actions"><button :disabled="anyRunning || gateways.length >= 8" @click="addGateway()">添加网关</button><button :disabled="anyRunning || gateways.length >= 8" @click="addGateway(true)">复制当前</button><button class="danger" :disabled="anyRunning || gateways.length <= 1" @click="deleteGateway(activeGateway)">删除</button><select :value="selectedGatewayKey" aria-label="选择网关" @change="selectGateway(gateways.find(g => g.key === $event.target.value))"><option v-for="gateway in gateways" :key="gateway.key" :value="gateway.key">{{ displayName(gateway) }}→{{ gatewayDeviceCount(gateway.key) }}台设备</option></select><span class="status" :class="{ running: currentSession }"><i></i>{{ currentSession ? '演示中' : '未连接' }}</span></div></header>
          <div class="gateway-config"><label class="broker-field"><span>Broker 地址</span><input v-model="activeGateway.brokerUrl" :disabled="!!currentSession" aria-label="Broker 地址" placeholder="tcp://主机:1883"></label><label><span>网关 ID</span><input v-model="activeGateway.gatewayId" :disabled="!!currentSession" aria-label="网关 ID"></label><label class="qos-field"><span>QoS</span><select v-model="activeGateway.qos" :disabled="!!currentSession" aria-label="QoS"><option>0</option><option>1</option><option>2</option></select></label><button class="run-button" :class="{ stop: currentSession }" @click="toggleDemo"><span>{{ currentSession ? '■' : '▶' }}</span>{{ currentSession ? '停止演示' : '开始演示' }}</button></div>
          <div v-if="expanded" class="advanced-config"><label><span>Client ID（留空自动生成）</span><input v-model="activeGateway.clientId" :disabled="!!currentSession" placeholder="演示配置" aria-label="Client ID"></label><label><span>自定义 SUB 主题</span><input v-model="activeGateway.downTopic" :disabled="!!currentSession" :placeholder="`firetopic/${activeGateway.gatewayId}/down`" aria-label="自定义 SUB 主题"></label><label><span>自定义 PUB 主题</span><input v-model="activeGateway.upTopic" :disabled="!!currentSession" :placeholder="`firetopic/${activeGateway.gatewayId}/up`" aria-label="自定义 PUB 主题"></label></div>
          <div class="gateway-footer"><div class="topic"><span class="tag sub">SUB</span><code>{{ downTopic }}</code><span class="tag pub">PUB</span><code>{{ upTopic }}</code></div><button class="text-button" @click="expanded = !expanded">{{ expanded ? '收起配置 ↑' : '展开配置 ↓' }}</button></div>
        </section>

        <div class="workspace-heading"><div><span class="dot"></span>设备工作区 <small>DEVICE WORKSPACE</small></div><span>选择设备 → 编辑数据 → 查看报文</span></div>
        <div class="workspace-grid">
          <section class="card devices-card">
            <header class="small-header"><h2>模拟设备</h2><span>{{ String(devices.length).padStart(2, '0') }}</span></header>
            <div class="device-tools"><button :disabled="anyRunning" @click="addDevice()">添加设备</button><button :disabled="anyRunning || !activeDevice" @click="addDevice(true)">复制当前</button><button class="danger" :disabled="anyRunning || devices.length <= 1 || !activeDevice" @click="removeDevice(activeDevice)">删除</button></div>
            <div class="device-select"><select :value="activeDevice?.id || ''" aria-label="选择模拟设备" @change="chooseDevice($event.target.value)"><option value="" disabled>选择设备</option><option v-for="device in devices" :key="device.id" :value="device.id">{{ device.name }}→地址{{ device.address }}</option></select></div>
            <div class="device-list-scroll"><button v-for="device in devices" :key="device.id" class="device-item" :class="{ selected: activeDevice?.id === device.id }" @click="chooseDevice(device.id)"><span class="device-symbol blue">⌁</span><div><strong>{{ device.name }}</strong><small>{{ device.modelId }}</small><span>{{ namedGateway(device.gatewayKey) }}<b>·</b>地址 {{ device.address }}</span></div><span class="selection-dot"></span></button></div>
            <template v-if="activeDevice"><div class="route-box"><div class="route-label">设备路由</div><strong>{{ activeDevice.name }}</strong><span class="route-line"><i></i><i></i><i></i></span><strong class="gateway-name">{{ boundName }}</strong><small>{{ deviceGateway?.brokerUrl || '尚未配置 Broker' }}</small><button class="outline-button" :disabled="anyRunning" @click="openBinding">{{ deviceGateway ? '更换绑定网关' : '绑定网关' }}<span>↗</span></button><div v-if="bindingOpen" class="binding-picker"><label>选择目标网关<select v-model="bindingTarget" aria-label="设备绑定网关"><option v-for="gateway in gateways" :key="gateway.key" :value="gateway.key">{{ displayName(gateway) }} · {{ gatewayDeviceCount(gateway.key) }}台设备</option></select></label><div><button class="primary" @click="bind">确认绑定</button><button @click="bindingOpen = false">取消</button></div></div><button v-if="deviceGateway" class="text-button unbind" :disabled="anyRunning" @click="unbind">解除绑定</button></div><p class="list-note">一个网关可绑定多台设备，一台设备只绑定一个网关。地址冲突时自动分配空闲地址。</p></template>
            <div class="list-footer"><span class="dot"></span>切换设备保留当前草稿</div>
          </section>

          <section class="card data-card">
            <header class="card-header editor-heading"><div class="card-title"><span class="icon-box blue">▤</span><div><h2>设备数据编辑</h2><p>{{ activeDevice ? `${activeDevice.modelId} · ${boundName} · 地址 ${activeDevice.address}` : '选择一台设备开始编辑' }}</p></div></div><select :value="activeDevice?.id || ''" aria-label="选择编辑设备" @change="chooseDevice($event.target.value)"><option value="" disabled>选择设备</option><option v-for="device in devices" :key="device.id" :value="device.id">{{ device.name }}</option></select></header>
            <template v-if="activeDevice">
              <div class="data-summary"><div class="summary-value"><span>烟雾曲线值</span><strong>{{ activeDevice.inputRegisters[0] }}<small>实时值</small></strong></div><div class="summary-value"><span>设备状态</span><strong class="state-value" :class="deviceSeverityClass"><i></i>{{ deviceSeverityClass === 'alarm' ? deviceAlarm : deviceSeverityClass === 'fault' ? '设备故障' : '正常运行' }}</strong></div><div class="summary-value"><span>环境温度</span><strong>{{ temperature }}</strong></div><div class="summary-value"><span>当前草稿</span><strong class="draft-label">{{ deviceSession ? dirty ? '待应用' : `已应用 · v${version}` : '本地编辑' }}</strong></div></div>
              <div class="preset-strip"><span>场景模板</span><button v-for="(label, key) in templates" :key="key" :class="{ active: selectedTemplate === key }" @click="setTemplate(key)"><i :class="key"></i>{{ label }}</button></div>
              <div class="register-tabs" role="tablist" aria-label="协议数据类型"><button role="tab" :aria-selected="dataTab === 'input'" :class="{ selected: dataTab === 'input' }" @click="setTab('input')">输入寄存器 <small>63</small></button><button role="tab" :aria-selected="dataTab === 'holding'" :class="{ selected: dataTab === 'holding' }" @click="setTab('holding')">保持寄存器 <small>39</small></button><button role="tab" :aria-selected="dataTab === 'coils'" :class="{ selected: dataTab === 'coils' }" @click="setTab('coils')">线圈 <small>10</small></button></div>
              <div class="editor-scroll">
                <details class="identity-editor"><summary>设备信息与版本 <span>{{ activeDevice.softwareVersion }}</span></summary><div class="identity-grid"><label>设备名称<input v-model="activeDevice.name" :disabled="anyRunning" aria-label="设备名称"></label><label>设备标识<input v-model="activeDevice.modelId" :disabled="anyRunning" aria-label="设备标识"></label><label>从站地址（1–247）<input type="number" :value="activeDevice.address" min="1" max="247" :disabled="anyRunning" aria-label="从站地址" @change="updateAddress(activeDevice, $event.target.value); $event.target.value = activeDevice.address"></label><label>设备序列号<input :value="activeDevice.serialNumber" maxlength="11" aria-label="设备序列号" @input="updateVersion(activeDevice, 'serialNumber', 0x17, 11, $event.target.value)"><small>0x0017–0x0021 · ASCII</small></label><label>硬件版本<input :value="activeDevice.hardwareVersion" maxlength="14" aria-label="硬件版本" @input="updateVersion(activeDevice, 'hardwareVersion', 0x22, 14, $event.target.value)"><small>0x0022–0x002F · ASCII</small></label><label>软件版本<input :value="activeDevice.softwareVersion" maxlength="16" aria-label="软件版本" @input="updateVersion(activeDevice, 'softwareVersion', 0x30, 16, $event.target.value)"><small>0x0030–0x003F · ASCII</small></label></div></details>
                <div class="table-toolbar"><div class="filter-chips" v-if="dataTab === 'input'"><button :class="{ active: section === 'all' }" @click="section = 'all'">全部字段</button><button :class="{ active: section === 'status' }" @click="section = 'status'">状态与测量</button><button :class="{ active: section === 'info' }" @click="section = 'info'">设备信息</button></div><span v-else class="field-count">{{ registerRows.length }} 个协议字段</span><label class="search-field"><span>⌕</span><input v-model="search" aria-label="搜索协议字段" placeholder="搜索字段 / 地址"></label></div>
                <div class="register-table">
                  <div class="register-head"><span>协议地址</span><span>字段名称</span><span>{{ dataTab === 'coils' ? '开关状态' : '数值 / 选择' }}</span><span>HEX</span></div>
                  <div v-for="row in filteredRows" :key="`${dataTab}-${row.address}`" class="register-row" :class="{ 'ascii-row': row.field }">
                    <code class="register-address">{{ address(row.address) }}<small v-if="row.endAddress">–{{ address(row.endAddress) }}</small></code>
                    <span class="field-name" :title="row.name">{{ row.name }}</span>
                    <label v-if="dataTab === 'coils'" class="switch-label">
                      <input v-model="activeDevice.coils[row.address - 1]" type="checkbox" :aria-label="row.name"><span class="switch-track"><i></i></span><small>{{ activeDevice.coils[row.address - 1] ? '开启' : '关闭' }}</small>
                    </label>
                    <button v-else-if="dataTab === 'input' && row.address === 2" class="fault-trigger" popovertarget="early-demo-fault-options" aria-label="故障类型" :aria-expanded="faultOpen" :title="faultSummary" @click="positionFaultMenu">
                      <span>{{ faultSummary }}</span><span>⌄</span>
                    </button>
                    <input v-else-if="row.field" :value="activeDevice[row.field]" :maxlength="row.count" :aria-label="row.name" @input="updateVersion(activeDevice, row.field, row.address, row.count, $event.target.value)">
                    <select v-else-if="fieldOptions(dataTab, row.address, row.value).length" v-model.number="selectedRegisters[row.address - 1]" :aria-label="row.name">
                      <option v-for="option in fieldOptions(dataTab, row.address, row.value)" :key="option.value" :value="option.value">{{ option.label }}</option>
                    </select>
                    <input v-else v-model.number="selectedRegisters[row.address - 1]" type="number" :min="numberRange(dataTab, row.address)[0]" :max="numberRange(dataTab, row.address)[1]" :aria-label="row.name">
                    <code class="register-hex" :title="row.field ? groupedHex(row) : ''">{{ row.field ? groupedHex(row) : dataTab === 'coils' ? activeDevice.coils[row.address - 1] ? '0001' : '0000' : hex(selectedRegisters[row.address - 1]) }}</code>
                  </div>
                  <div v-if="!filteredRows.length" class="empty">没有匹配的协议字段</div>
                </div>
              </div>
              <p v-if="notice" class="inline-notice" role="status">{{ notice }}</p>
              <footer class="editor-footer"><span><i class="dot" :class="{ amber: dirty }"></i>{{ deviceSession ? dirty ? '有未应用修改' : `演示版本 v${version} · 已应用` : '本地草稿 · 修改实时反映到预览' }}</span><button class="primary" @click="apply">应用当前网关数据 <span>↗</span></button></footer>
            </template><div v-else class="empty">此网关还没有设备，添加一台开始编辑。</div>
          </section>

          <section class="card preview-stack">
            <div class="packet-section"><header class="card-header"><div class="card-title"><span class="icon-box dark-icon">⌗</span><div><h2>报文预览</h2><p>Modbus RTU · 原始二进制帧</p></div></div><div class="preview-picker"><select :value="activeDevice?.id || ''" aria-label="选择报文预览设备" @change="chooseDevice($event.target.value)"><option value="" disabled>选择设备</option><option v-for="device in devices" :key="device.id" :value="device.id">{{ device.name }}→{{ namedGateway(device.gatewayKey) }}</option></select><span class="local-chip">本地草稿</span></div></header><div v-if="activeDevice" class="packet-body"><div class="packet-route"><span>{{ activeDevice.name }}</span><i>→</i><strong>{{ boundName }}</strong></div><div class="packet-row"><div><span class="frame-direction tx">TX</span><span>下行查询</span><small>FC04 · 1–22</small></div><code>{{ queryFrame }}</code></div><div class="packet-divider"></div><div class="packet-row"><div><span class="frame-direction rx">RX</span><span>设备应答</span><small>{{ (responseFrame.length + 1) / 3 }} bytes</small></div><code class="response-hex">{{ responseFrame }}</code></div><div class="packet-bottom"><span><i class="dot"></i>CRC16 · 低字节在前</span><button class="text-button" @click="preview">预览应答 ↗</button></div><div class="packet-topics"><div><span class="tag sub">SUB</span><code>{{ deviceDownTopic || '未绑定网关' }}</code></div><div><span class="tag pub">PUB</span><code>{{ deviceUpTopic || '未绑定网关' }}</code></div></div></div><div v-else class="empty">选择设备后预览报文</div></div>
            <div class="activity-section"><header class="card-header"><div class="card-title"><span class="icon-box lavender">≋</span><div><h2>模拟活动</h2><p>草稿、绑定与本地预览记录</p></div></div><span class="activity-total">{{ logs.length }}</span></header><div class="activity-list"><div v-for="(entry, index) in logs.slice(0, 12)" :key="`${entry.time}-${index}`" class="activity-row"><div><time>{{ entry.time }}</time><span class="log-kind">{{ entry.kind }}</span></div><p>{{ entry.message }}</p></div></div><div class="activity-footer"><i class="dot"></i>本地预览 {{ previewCount }} 次 · MQTT 实际收发 0</div></div>
          </section>
        </div>
        <footer class="page-footer"><span><i class="dot"></i>独立 Demo · 刷新后恢复示例数据</span><span>TOOLHELPER / DEVICE LAB</span></footer>
      </main>
    </div>
  </div>
  <Teleport to="body">
    <div v-if="activeDevice" id="early-demo-fault-options" ref="faultMenu" popover="auto" class="fault-options" :style="faultPosition" role="group" aria-label="故障类型选项" @toggle="faultOpen = $event.newState === 'open'">
      <label v-for="option in faultOptions" :key="option.bit"><input type="checkbox" :checked="isFaultSelected(option.bit)" @change="updateFault(option.bit, $event.target.checked)">{{ option.label }}</label>
    </div>
  </Teleport>
</template>
