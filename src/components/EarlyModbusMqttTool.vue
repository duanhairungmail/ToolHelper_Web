<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useEarlyModbusMqtt } from '@/composables/useEarlyModbusMqtt'
import { useMqttModbusSession } from '@/composables/useMqttModbusSession'
import { useEarlyProtocolWorkbench, registerAddress as address, registerHex as hex } from '@/composables/useEarlyProtocolWorkbench'

const editor = useEarlyModbusMqtt()
const runtime = useMqttModbusSession(editor)
const { sessions, busy, error, ready, username, password, active: currentSession, refresh } = runtime
const { gateways, devices, selectedGatewayKey, activeGateway, activeDevice, gatewayDevices,
  deviceGateway, deviceDownTopic, deviceUpTopic, dataTab, registerRows, selectedTemplate, templates,
  deviceAlarm, deviceSeverityClass, faultSummary, temperature, faultOptions, isFaultSelected,
  updateFault, fieldOptions, numberRange, updateVersion, queryFrame, responseFrame, logs,
  gatewayDeviceCount, gatewayMeterCount, gatewayIoCount, selectGateway, updateAddress, setTemplate,
  previewCount, running, interval, togglePreview } = editor
const { expanded, bindingOpen, bindingTarget, search, section, locked, displayName, namedGateway,
  boundName, deviceCount, compatible, canAddDevice, topics, deviceSession, version, dirty, canApply,
  canConnect, traffic, filteredRows, selectedRegisters, groupedHex, chooseDevice, addDevice,
  addGateway, removeDevice, removeGateway, openBinding, bind, unbind, toggleRun, apply, preview, setTab
} = useEarlyProtocolWorkbench(editor, runtime)

const faultMenu = ref(null), faultOpen = ref(false), faultPosition = ref({})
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
  // 浮层内部可滚动；外层滚动时收起，避免浮层与触发按钮错位。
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
</script>

<template>
<main class="early-workbench">
  <div class="page-title"><div><h2 class="workbench-title">设备工作台</h2><p>选择设备、编辑协议数据，并按实际网关路由应答查询。</p></div><div class="page-metrics"><span><strong>{{ String(devices.length).padStart(2, '0') }}</strong>模拟设备</span><i></i><span><strong>{{ String(gateways.length).padStart(2, '0') }}</strong>MQTT 网关</span></div></div>
  <div class="simulator-notice"><span class="info-icon">i</span><span>Java 服务订阅 SUB 原始 RTU 查询，按绑定设备的数据应答到 PUB；编辑后需应用到运行会话。本地预览不会发送网络消息。</span><span class="notice-label">MQTT · RTU</span></div>

  <section class="card gateway-card">
    <header class="card-header"><div class="card-title"><span class="icon-box blue">⇄</span><div><h2>MQTT 连接配置</h2><p>{{ gatewayDevices.length }} 台设备绑定当前网关 · {{ sessions.length }} 个运行会话</p></div></div><div class="header-actions"><button :disabled="locked || gateways.length >= 8" @click="addGateway()">添加网关</button><button :disabled="locked || gateways.length >= 8" @click="addGateway(true)">复制当前</button><button class="danger" :disabled="locked || gateways.length <= 1" @click="removeGateway">删除</button><select :value="selectedGatewayKey" aria-label="选择网关" @change="selectGateway(gateways.find(g => g.key === $event.target.value))"><option v-for="gateway in gateways" :key="gateway.key" :value="gateway.key">{{ displayName(gateway) }}→{{ deviceCount(gateway.key) }}台设备</option></select><span class="status" :class="{ running: currentSession?.state === 'RUNNING' }"><i></i>{{ currentSession?.state || '未连接' }}</span></div></header>
    <div class="gateway-config"><label class="broker-field"><span>Broker 地址</span><input v-model="activeGateway.brokerUrl" :disabled="!!currentSession || busy || !ready" aria-label="Broker 地址" placeholder="tcp://主机:1883"></label><label><span>网关 ID</span><input v-model="activeGateway.gatewayId" :disabled="!!currentSession || busy || !ready" aria-label="网关 ID"></label><label class="qos-field"><span>QoS</span><select v-model="activeGateway.qos" :disabled="!!currentSession || busy || !ready" aria-label="QoS"><option>0</option><option>1</option><option>2</option></select></label><button class="run-button" :class="{ stop: currentSession }" :disabled="busy || (!currentSession && !canConnect)" @click="toggleRun"><span>{{ currentSession ? '■' : '▶' }}</span>{{ currentSession ? '停止当前网关' : '连接当前网关' }}</button></div>
    <div v-if="expanded" class="advanced-config"><label><span>Client ID（留空自动生成）</span><input v-model="activeGateway.clientId" :disabled="!!currentSession || busy || !ready" placeholder="留空由服务端生成" aria-label="Client ID"></label><label><span>用户名（可选）</span><input v-model="username" :disabled="!!currentSession || busy || !ready" autocomplete="off" aria-label="MQTT 用户名"></label><label><span>密码（连接后清空）</span><input v-model="password" :disabled="!!currentSession || busy || !ready" type="password" autocomplete="new-password" aria-label="MQTT 密码"></label><label><span>自定义 SUB 主题</span><input v-model="activeGateway.downTopic" :disabled="!!currentSession || busy || !ready || !compatible(selectedGatewayKey)" :placeholder="`firetopic/${activeGateway.gatewayId}/down`" aria-label="自定义 SUB 主题"></label><label><span>自定义 PUB 主题</span><input v-model="activeGateway.upTopic" :disabled="!!currentSession || busy || !ready || !compatible(selectedGatewayKey)" :placeholder="`firetopic/${activeGateway.gatewayId}/up`" aria-label="自定义 PUB 主题"></label></div>
    <div class="gateway-footer"><div class="topic"><span class="tag sub">SUB</span><code>{{ topics.sub }}</code><span class="tag pub">PUB</span><code>{{ topics.pub }}</code></div><button class="text-button" :disabled="busy" @click="refresh">刷新状态</button><button class="text-button" :aria-expanded="expanded" @click="expanded = !expanded">{{ expanded ? '收起配置 ↑' : '展开配置 ↓' }}</button></div>
            <div class="runtime-feedback">
            <p v-if="error" class="mqtt-error" role="alert">{{ error }}</p>
            <p v-if="gatewayIoCount(selectedGatewayKey)">此网关已绑定 I/O，请进入“电表与 I/O 模拟”工作台连接；此处仍可查看极早期设备。</p>
            <p v-else-if="gatewayMeterCount(selectedGatewayKey)">此网关绑定 {{ gatewayMeterCount(selectedGatewayKey) }} 块电表，使用电表固定主题；极早期设备草稿仍可查看。</p>
            <p v-if="currentSession">配置版本 {{ currentSession.version }} · 收到 {{ currentSession.received || 0 }} · 发布 {{ currentSession.published || 0 }} · 过滤 {{ currentSession.filtered || 0 }} · 丢弃 {{ currentSession.dropped || 0 }}<span v-if="currentSession.error"> · {{ currentSession.error }}</span></p>
            <p v-if="locked">等待状态确认，并停止全部运行网关后，才可添加、删除或更改设备绑定。</p>
            <p>收到查询后才应答；离开页面停止续租，60 秒内释放连接。</p>
          </div>
        </section>

  <div class="workspace-heading"><div><span class="dot"></span>设备工作区 <small>DEVICE WORKSPACE</small></div><span>选择设备 → 编辑数据 → 查看报文</span></div>
  <div class="workspace-grid">
    <section class="card devices-card">
      <header class="small-header"><h2>模拟设备</h2><span>{{ String(devices.length).padStart(2, '0') }}</span></header>
      <div class="device-tools"><button :disabled="!canAddDevice" @click="addDevice()">添加设备</button><button :disabled="!canAddDevice || !activeDevice" @click="addDevice(true)">复制当前</button><button class="danger" :disabled="locked || devices.length <= 1 || !activeDevice" @click="removeDevice">删除</button></div>
      <div class="device-select"><select :value="activeDevice?.id || ''" aria-label="选择模拟设备" @change="chooseDevice($event.target.value)"><option value="" disabled>选择设备</option><option v-for="device in devices" :key="device.id" :value="device.id">{{ device.name }}→地址{{ device.address }}</option></select></div>
      <div class="device-list-scroll"><button v-for="device in devices" :key="device.id" class="device-item" :class="{ selected: activeDevice?.id === device.id }" @click="chooseDevice(device.id)"><span class="device-symbol blue">⌁</span><div><strong>{{ device.name }}</strong><small>{{ device.modelId }}</small><span>{{ namedGateway(device.gatewayKey) }}<b>·</b>地址 {{ device.address }}</span></div><span class="selection-dot"></span></button></div>
      <template v-if="activeDevice"><div class="route-box"><div class="route-label">设备路由</div><strong>{{ activeDevice.name }}</strong><span class="route-line"><i></i><i></i><i></i></span><strong class="gateway-name">{{ boundName }}</strong><small>{{ deviceGateway?.brokerUrl || '尚未配置 Broker' }}</small><button class="outline-button" :disabled="locked" @click="openBinding">{{ deviceGateway ? '更换绑定网关' : '绑定网关' }}<span>↗</span></button><div v-if="bindingOpen" class="binding-picker"><label>选择目标网关<select v-model="bindingTarget" aria-label="设备绑定网关"><option value="" disabled>选择可用网关</option><option v-for="gateway in gateways" :key="gateway.key" :value="gateway.key" :disabled="!compatible(gateway.key)">{{ displayName(gateway) }} · {{ gatewayMeterCount(gateway.key) ? '已绑定电表' : gatewayIoCount(gateway.key) ? '已绑定 I/O' : `${gatewayDeviceCount(gateway.key)}台设备` }}</option></select></label><div><button class="primary" :disabled="locked || !bindingTarget || !compatible(bindingTarget)" @click="bind">确认绑定</button><button @click="bindingOpen = false">取消</button></div></div><button v-if="deviceGateway" class="text-button unbind" :disabled="locked" @click="unbind">解除绑定</button></div><p class="list-note">一个网关可绑定多台设备，一台设备只绑定一个网关。地址冲突时自动分配空闲地址；已绑定电表或 I/O 的网关不可选择。</p></template>
      <div class="list-footer"><span class="dot"></span>切换设备保留当前草稿</div>
    </section>

    <section class="card data-card">
      <header class="card-header editor-heading"><div class="card-title"><span class="icon-box blue">▤</span><div><h2>设备数据编辑</h2><p>{{ activeDevice ? `${activeDevice.modelId} · ${boundName} · 地址 ${activeDevice.address}` : '选择一台设备开始编辑' }}</p></div></div><select :value="activeDevice?.id || ''" aria-label="选择编辑设备" @change="chooseDevice($event.target.value)"><option value="" disabled>选择设备</option><option v-for="device in devices" :key="device.id" :value="device.id">{{ device.name }}</option></select></header>
      <template v-if="activeDevice">
        <div class="data-summary"><div class="summary-value"><span>烟雾曲线值</span><strong>{{ activeDevice.inputRegisters[0] }}<small>实时值</small></strong></div><div class="summary-value"><span>设备状态</span><strong class="state-value" :class="deviceSeverityClass"><i></i>{{ deviceSeverityClass === 'alarm' ? deviceAlarm : deviceSeverityClass === 'fault' ? '设备故障' : '正常运行' }}</strong></div><div class="summary-value"><span>环境温度</span><strong>{{ temperature }}</strong></div><div class="summary-value"><span>当前草稿</span><strong class="draft-label">{{ deviceSession ? dirty ? '待应用' : `已应用 · v${version}` : '本地编辑' }}</strong></div></div>
        <div class="preset-strip"><span>场景模板</span><button v-for="(label, key) in templates" :key="key" :class="{ active: selectedTemplate === key }" @click="setTemplate(key)"><i :class="key"></i>{{ label }}</button></div>
        <div class="register-tabs" role="tablist" aria-label="协议数据类型"><button role="tab" :aria-selected="dataTab === 'input'" :class="{ selected: dataTab === 'input' }" @click="setTab('input')">输入寄存器 <small>63</small></button><button role="tab" :aria-selected="dataTab === 'holding'" :class="{ selected: dataTab === 'holding' }" @click="setTab('holding')">保持寄存器 <small>39</small></button><button role="tab" :aria-selected="dataTab === 'coils'" :class="{ selected: dataTab === 'coils' }" @click="setTab('coils')">线圈 <small>10</small></button></div>
        <div class="editor-scroll">
          <details class="identity-editor"><summary>设备信息与版本 <span>{{ activeDevice.softwareVersion }}</span></summary><div class="identity-grid"><label>设备名称<input v-model="activeDevice.name" :disabled="locked" aria-label="设备名称"></label><label>设备标识<input v-model="activeDevice.modelId" :disabled="locked" aria-label="设备标识"></label><label>从站地址（1–247）<input type="number" :value="activeDevice.address" min="1" max="247" :disabled="locked" aria-label="从站地址" @change="updateAddress(activeDevice, $event.target.value); $event.target.value = activeDevice.address"></label><label>设备序列号<input :value="activeDevice.serialNumber" maxlength="11" aria-label="设备序列号" @input="updateVersion(activeDevice, 'serialNumber', 0x17, 11, $event.target.value)"><small>0x0017–0x0021 · ASCII</small></label><label>硬件版本<input :value="activeDevice.hardwareVersion" maxlength="14" aria-label="硬件版本" @input="updateVersion(activeDevice, 'hardwareVersion', 0x22, 14, $event.target.value)"><small>0x0022–0x002F · ASCII</small></label><label>软件版本<input :value="activeDevice.softwareVersion" maxlength="16" aria-label="软件版本" @input="updateVersion(activeDevice, 'softwareVersion', 0x30, 16, $event.target.value)"><small>0x0030–0x003F · ASCII</small></label></div><p class="encoding-note">每个地址存一个 ASCII 字符，字符码位于 16 位寄存器低字节，高字节为 00。协议称软件版本 14 字节，与 0x0030–0x003F 的 16 个地址不一致；示例版本按 15 个字符加 00 填充，仍需现场报文确认。</p></details>
          <div class="table-toolbar"><div class="filter-chips" v-if="dataTab === 'input'"><button :class="{ active: section === 'all' }" @click="section = 'all'">全部字段</button><button :class="{ active: section === 'status' }" @click="section = 'status'">状态与测量</button><button :class="{ active: section === 'info' }" @click="section = 'info'">设备信息</button></div><span v-else class="field-count">{{ registerRows.length }} 个协议字段</span><label class="search-field"><span>⌕</span><input v-model="search" aria-label="搜索协议字段" placeholder="搜索字段 / 地址"></label></div>
          <div class="register-table">
            <div class="register-head"><span>协议地址</span><span>字段名称</span><span>{{ dataTab === 'coils' ? '开关状态' : '数值 / 选择' }}</span><span>HEX</span></div>
            <div v-for="row in filteredRows" :key="`${dataTab}-${row.address}`" class="register-row" :class="{ 'ascii-row': row.field }">
              <code class="register-address">{{ address(row.address) }}<small v-if="row.endAddress">–{{ address(row.endAddress) }}</small></code>
              <span class="field-name" :title="row.name">{{ row.name }}</span>
              <label v-if="dataTab === 'coils'" class="switch-label">
                <input v-model="activeDevice.coils[row.address - 1]" type="checkbox" :aria-label="row.name"><span class="switch-track"><i></i></span><small>{{ activeDevice.coils[row.address - 1] ? '开启' : '关闭' }}</small>
              </label>
              <button v-else-if="dataTab === 'input' && row.address === 2" class="fault-trigger" popovertarget="early-protocol-fault-options" aria-label="故障类型" :aria-expanded="faultOpen" :title="faultSummary" @click="positionFaultMenu">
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
        
        <footer class="editor-footer"><span><i class="dot" :class="{ amber: dirty }"></i>{{ deviceSession ? dirty ? '有未应用修改' : `运行版本 v${version} · 已应用` : '本地草稿 · 修改实时反映到预览' }}</span><button class="primary" :disabled="!canApply" @click="apply">应用当前网关数据 <span>↗</span></button></footer>
      </template><div v-else class="empty">此网关还没有设备，添加一台开始编辑。</div>
    </section>

    <section class="card preview-stack">
      <div class="packet-section"><header class="card-header"><div class="card-title"><span class="icon-box dark-icon">⌗</span><div><h2>报文预览</h2><p>Modbus RTU · 原始二进制帧</p></div></div><div class="preview-picker"><select :value="activeDevice?.id || ''" aria-label="选择报文预览设备" @change="chooseDevice($event.target.value)"><option value="" disabled>选择设备</option><option v-for="device in devices" :key="device.id" :value="device.id">{{ device.name }}→{{ namedGateway(device.gatewayKey) }}</option></select><span class="local-chip">本地草稿</span></div></header><div v-if="activeDevice" class="packet-body"><div class="packet-route"><span>{{ activeDevice.name }}</span><i>→</i><strong>{{ boundName }}</strong></div><div class="packet-row"><div><span class="frame-direction tx">TX</span><span>下行查询</span><small>FC04 · 1–22</small></div><code>{{ queryFrame }}</code></div><div class="packet-divider"></div><div class="packet-row"><div><span class="frame-direction rx">RX</span><span>设备应答</span><small>{{ (responseFrame.length + 1) / 3 }} bytes</small></div><code class="response-hex">{{ responseFrame }}</code></div><div class="packet-bottom"><span><i class="dot"></i>CRC16 · 低字节在前</span><button class="text-button" @click="preview">预览应答 ↗</button></div><div class="preview-controls"><label>预览间隔<select v-model="interval" aria-label="预览间隔"><option value="1000">1 秒</option><option value="2000">2 秒</option><option value="5000">5 秒</option></select></label><button :disabled="!gatewayDevices.length && !running" @click="togglePreview">{{ running ? '停止自动预览' : '自动预览' }}</button></div><div class="packet-topics"><div><span class="tag sub">SUB</span><code>{{ deviceDownTopic || '未绑定网关' }}</code></div><div><span class="tag pub">PUB</span><code>{{ deviceUpTopic || '未绑定网关' }}</code></div></div></div><div v-else class="empty">选择设备后预览报文</div></div>
      <div class="activity-section"><header class="card-header"><div class="card-title"><span class="icon-box lavender">≋</span><div><h2>模拟活动</h2><p>MQTT 运行事件与本地预览记录</p></div></div><span class="activity-total">{{ logs.length }}</span></header><div class="activity-list"><div v-for="(entry, index) in logs.slice(0, 12)" :key="`${entry.time}-${index}`" class="activity-row"><div><time>{{ entry.time }}</time><span class="log-kind">{{ entry.kind }}</span></div><p>{{ entry.message }}</p></div></div><div class="activity-footer"><i class="dot"></i>本地预览 {{ previewCount }} 次 · MQTT 收到 {{ traffic.received }} / 发布 {{ traffic.published }}</div></div>
    </section>
  </div>
  <footer class="page-footer"><span><i class="dot"></i>草稿切换工具时保留 · 刷新后按运行会话恢复</span><span>TOOLHELPER / DEVICE LAB</span></footer>
</main>
  <Teleport to="body">
    <div v-if="activeDevice" id="early-protocol-fault-options" ref="faultMenu" popover="auto" class="fault-options" :style="faultPosition" role="group" aria-label="故障类型选项" @toggle="faultOpen = $event.newState === 'open'">
      <label v-for="option in faultOptions" :key="option.bit"><input type="checkbox" :checked="isFaultSelected(option.bit)" @change="updateFault(option.bit, $event.target.checked)">{{ option.label }}</label>
    </div>
  </Teleport>
</template>

<style scoped>
*{
  box-sizing:border-box
}
button,input,select{
  font:inherit
}
button,select,summary{
  cursor:pointer
}
button{
  border:1px solid #dfe5ee;
  border-radius:6px;
  background:#fff;
  color:#5c6a80;
  padding:7px 11px;
  white-space:nowrap;
  transition:background .15s,border-color .15s
}
button:hover:not(:disabled){
  border-color:#a5bef3;
  background:#f4f8ff;
  color:#3266c7
}
button:disabled{
  cursor:not-allowed;
  opacity:.45
}
button:focus-visible,summary:focus-visible{
  outline:2px solid #84aaf2;
  outline-offset:2px
}
input,select{
  height:34px;
  min-width:0;
  border:1px solid #dfe5ee;
  border-radius:6px;
  padding:6px 10px;
  color:#34425a;
  background:#fff;
  outline:none
}
input:focus,select:focus{
  border-color:#7ba5f0;
  box-shadow:0 0 0 3px #4179e810
}
input:disabled,select:disabled{
  background:#f6f8fb;
  color:#8d98a8
}
input::placeholder{
  color:#a0aabb
}
label{
  min-width:0
}
code{
  font-family:Consolas,"SFMono-Regular",monospace;
  font-size:12px
}
h1,h2,p{
  margin:0
}
h2{
  font-size:14px;
  font-weight:650;
  letter-spacing:.2px
}
small{
  font-size:11px
}
.early-workbench{
  max-width:1720px;
  margin:auto
}
.page-title{
  display:flex;
  align-items:center;
  justify-content:space-between;
  margin-bottom:21px;
  gap:20px
}
.eyebrow{
  font-size:9px;
  letter-spacing:1.7px;
  color:#8a9ab2;
  margin-bottom:9px
}
h1{
  font-size:24px;
  letter-spacing:.4px;
  font-weight:650;
  display:flex;
  gap:12px;
  align-items:center
}
h1 span{
  font-size:10px;
  border:1px solid #e0e6f0;
  border-radius:4px;
  color:#90a0b8;
  padding:3px 7px;
  letter-spacing:0;
  font-weight:400
}
.page-title p{
  font-size:11px;
  color:#929eb1;
  margin-top:9px
}
.page-metrics{
  display:flex;
  align-items:center;
  gap:24px;
  padding-right:8px
}
.page-metrics>span{
  display:flex;
  flex-direction:column;
  gap:4px;
  font-size:10px;
  color:#93a0b3
}
.page-metrics strong{
  font-size:23px;
  color:#526582;
  font-weight:500;
  font-variant-numeric:tabular-nums;
  letter-spacing:1px
}
.page-metrics>i{
  height:30px;
  width:1px;
  background:#e0e6ef
}
.simulator-notice{
  display:flex;
  gap:10px;
  align-items:center;
  border:1px solid #e0e9f8;
  border-radius:7px;
  background:#f0f5fd;
  color:#7c91b1;
  font-size:11px;
  padding:11px 14px;
  margin-bottom:18px;
  line-height:1.6
}
.info-icon{
  flex-shrink:0;
  width:14px;
  height:14px;
  border:1px solid #89a8dc;
  border-radius:50%;
  display:grid;
  place-items:center;
  font:10px Georgia;
  color:#668cc9
}
.notice-label{
  margin-left:auto;
  white-space:nowrap;
  font-size:8px;
  letter-spacing:1px;
  color:#93a9c9
}
.card{
  background:#fff;
  border:1px solid var(--border);
  border-radius:10px;
  min-width:0;
  box-shadow:0 2px 4px #1c355202
}
.card-header{
  display:flex;
  align-items:center;
  justify-content:space-between;
  padding:18px;
  gap:12px
}
.card-title{
  display:flex;
  align-items:center;
  gap:10px;
  min-width:0
}
.card-title p{
  color:#99a4b5;
  font-size:10px;
  margin-top:6px;
  line-height:1.4
}
.icon-box{
  width:32px;
  height:32px;
  border:1px solid #e6edfa;
  border-radius:8px;
  display:grid;
  place-items:center;
  font-size:19px;
  flex-shrink:0
}
.blue{
  background:#f0f5ff;
  color:#5383da
}
.dark-icon{
  background:#f5f7fb;
  color:#6a7d98;
  border-color:#e8edf5
}
.lavender{
  background:#f5f3fd;
  border-color:#eae5fa;
  color:#9483c8
}
.header-actions{
  display:flex;
  align-items:center;
  gap:7px
}
.header-actions button{
  font-size:11px;
  padding:6px 9px
}
.danger{
  color:#c97b7e
}
.header-actions>select{
  width:175px;
  font-size:11px;
  height:30px
}
.status{
  display:flex;
  align-items:center;
  gap:6px;
  color:#9aa4b4;
  font-size:10px;
  white-space:nowrap;
  margin-left:6px
}
.status i{
  width:6px;
  height:6px;
  background:#b5bfcd;
  border-radius:50%
}
.status.running{
  color:#41a68c
}
.status.running i{
  background:#43b598
}
.gateway-config{
  display:grid;
  grid-template-columns:minmax(230px,1.6fr) minmax(170px,1fr) 90px 125px;
  gap:14px;
  align-items:end;
  padding:0 18px 17px
}
.gateway-config label,.advanced-config label{
  display:flex;
  flex-direction:column;
  gap:7px
}
.gateway-config label>span,.advanced-config label>span{
  font-size:10px;
  color:#8995a7
}
.gateway-config input{
  width:100%
}
.run-button{
  height:34px;
  background:var(--blue);
  border-color:var(--blue);
  color:#fff;
  font-size:11px
}
.run-button>span{
  margin-right:9px;
  font-size:10px
}
.run-button:hover:not(:disabled),button.primary:hover:not(:disabled){
  background:#346bd6;
  border-color:#346bd6;
  color:white
}
.run-button.stop{
  background:#fdf4f3;
  color:#bc6e69;
  border-color:#edd6d3
}
.gateway-footer{
  border-top:1px solid #edf0f6;
  padding:11px 18px;
  display:flex;
  align-items:center;
  justify-content:space-between;
  gap:12px;
  background:#fdfefe;
  border-radius:0 0 10px 10px
}
.topic{
  display:flex;
  align-items:center;
  gap:9px;
  min-width:0;
  flex-wrap:wrap
}
.topic code{
  font-size:11px;
  color:#7d8ca3
}
.tag{
  font-size:8px;
  font-weight:600;
  border-radius:3px;
  letter-spacing:.4px;
  padding:3px 5px;
  display:inline-block;
  flex-shrink:0
}
.tag.sub{
  background:#eaf2ff;
  color:#6991d5
}
.tag.pub{
  background:#eaf7f3;
  color:#62a58e;
  margin-left:9px
}
.text-button{
  border:0;
  background:transparent;
  padding:2px;
  color:#8092ad;
  font-size:10px
}
.advanced-config{
  display:grid;
  grid-template-columns:1fr 1fr 1fr;
  padding:0 18px 18px;
  gap:14px
}
.workspace-heading{
  margin:23px 1px 13px;
  display:flex;
  align-items:center;
  justify-content:space-between;
  font-size:12px;
  color:#586b86
}
.workspace-heading>div{
  display:flex;
  align-items:center;
  gap:8px
}
.workspace-heading small{
  font-size:8px;
  color:#a8b3c3;
  letter-spacing:1.2px;
  margin-left:5px
}
.workspace-heading>span{
  font-size:10px;
  color:#a3adbc
}
.dot{
  display:inline-block;
  width:5px;
  height:5px;
  background:#68b7a1;
  border-radius:50%;
  margin-right:5px;
  vertical-align:middle;
  flex-shrink:0
}
.workspace-grid{
  display:grid;
  grid-template-columns:222px minmax(410px,1fr) 324px;
  grid-template-rows:minmax(0,1fr);
  height:780px;
  gap:16px;
  align-items:stretch
}
.workspace-grid>.card{
  height:100%;
  min-height:0
}
.devices-card{
  display:flex;
  flex-direction:column;
  overflow:auto;
  padding-bottom:14px
}
.small-header{
  padding:19px 16px 15px;
  display:flex;
  align-items:center;
  justify-content:space-between
}
.small-header>span{
  color:#a2aec0;
  background:#f3f6fa;
  font-size:10px;
  padding:3px 6px;
  border-radius:4px
}
.device-tools{
  display:flex;
  gap:5px;
  margin:0 13px 11px
}
.device-tools button{
  font-size:10px;
  padding:6px 8px;
  flex:1
}
.device-select{
  margin:0 13px 13px
}
.device-select select{
  width:100%;
  font-size:11px
}
.device-list-scroll{
  padding:0 10px;
  max-height:285px;
  overflow:auto
}
.device-item{
  display:flex;
  align-items:center;
  gap:9px;
  width:100%;
  text-align:left;
  border:1px solid transparent;
  padding:12px 9px;
  margin-bottom:7px;
  border-radius:7px;
  background:#fff
}
.device-item.selected{
  background:#f2f6ff;
  border-color:#dbe6fa
}
.device-item>div{
  flex:1;
  min-width:0
}
.device-item strong{
  font-size:12px;
  font-weight:550;
  display:block;
  color:#496281;
  overflow:hidden;
  text-overflow:ellipsis
}
.device-item small{
  display:block;
  font-size:9px;
  color:#a2acc0;
  margin-top:5px
}
.device-item div>span{
  display:block;
  font-size:9px;
  color:#8b9bb1;
  margin-top:7px
}
.device-item b{
  font-weight:400;
  margin:0 7px;
  color:#c0cada
}
.device-symbol{
  display:grid;
  place-items:center;
  width:30px;
  height:34px;
  border-radius:6px;
  font-size:20px;
  flex-shrink:0
}
.device-item:not(.selected) .device-symbol{
  background:#f5f7fb;
  color:#a5b4ca
}
.selection-dot{
  width:7px;
  height:7px;
  border:1px solid #d5dfed;
  border-radius:50%;
  flex-shrink:0
}
.selected .selection-dot{
  background:#5e8fe7;
  border-color:#5e8fe7;
  box-shadow:0 0 0 3px #5e8fe710
}
.route-box{
  margin:17px 13px 0;
  border:1px solid #e7edf6;
  border-radius:8px;
  background:#fbfcfe;
  text-align:center;
  padding:13px 12px
}
.route-label{
  font-size:9px;
  color:#a0adbf;
  text-align:left;
  margin-bottom:16px;
  letter-spacing:1px
}
.route-box>strong{
  display:block;
  font-size:11px;
  font-weight:500;
  color:#5d7595
}
.route-line{
  display:flex;
  flex-direction:column;
  align-items:center;
  gap:3px;
  margin:8px auto
}
.route-line i{
  width:2px;
  height:2px;
  background:#b7c9e6;
  border-radius:50%
}
.route-line i:last-child{
  border:solid #aabfdd;
  border-width:0 1px 1px 0;
  width:5px;
  height:5px;
  background:none;
  transform:rotate(45deg);
  border-radius:0
}
.route-box>small{
  display:block;
  color:#a3afc1;
  font-size:9px;
  margin-top:6px;
  overflow-wrap:anywhere
}
.outline-button{
  width:100%;
  display:flex;
  justify-content:space-between;
  font-size:10px;
  color:#668bc2;
  border-color:#dbe5f5;
  margin-top:17px;
  background:#fff
}
.outline-button span{
  color:#9eb5d7
}
.unbind{
  margin-top:12px;
  color:#a9b4c5;
  font-size:9px
}
.binding-picker{
  margin-top:12px;
  text-align:left
}
.binding-picker label{
  display:grid;
  gap:7px;
  font-size:10px;
  color:#8a98ab
}
.binding-picker select{
  font-size:10px;
  width:100%
}
.binding-picker>div{
  display:flex;
  gap:6px;
  margin-top:8px
}
.binding-picker button{
  font-size:10px;
  flex:1
}
.primary{
  background:var(--blue);
  border-color:var(--blue);
  color:#fff
}
.list-note{
  font-size:10px;
  line-height:1.9;
  color:#a4afbf;
  margin:13px 17px 20px
}
.list-footer{
  font-size:9px;
  color:#a8b4c6;
  border-top:1px solid #f0f3f8;
  padding-top:14px;
  margin:auto 16px 0
}
.data-card{
  display:flex;
  flex-direction:column
}
.editor-heading select{
  max-width:150px;
  font-size:11px;
  height:30px
}
.data-summary{
  display:grid;
  grid-template-columns:1.1fr 1.2fr 1fr 1fr;
  margin:0 18px 15px;
  border:1px solid #e9eef7;
  background:#fbfcff;
  border-radius:7px;
  padding:13px 0
}
.summary-value{
  padding:0 12px;
  min-width:0;
  border-right:1px solid #e9eef7
}
.summary-value:last-child{
  border:0
}
.summary-value>span{
  display:block;
  font-size:9px;
  color:#94a2b8
}
.summary-value strong{
  font-size:19px;
  color:#536b8c;
  display:block;
  font-weight:500;
  margin-top:9px;
  white-space:nowrap
}
.summary-value strong small{
  display:inline;
  font-size:8px;
  color:#adb8c9;
  margin-left:6px;
  font-weight:400
}
.summary-value .state-value{
  font-size:11px;
  display:flex;
  align-items:center;
  gap:5px;
  line-height:23px
}
.state-value i{
  width:5px;
  height:5px;
  border-radius:50%;
  background:currentColor
}
.summary-value .normal{
  color:#64a893
}
.summary-value .alarm{
  color:#db7373
}
.summary-value .fault{
  color:#d9a251
}
.summary-value .draft-label{
  font-size:11px;
  line-height:23px;
  color:#9aa9c0
}
.preset-strip{
  display:flex;
  gap:7px;
  align-items:center;
  padding:0 18px 15px
}
.preset-strip>span{
  font-size:10px;
  color:#9ba8bc;
  margin-right:3px
}
.preset-strip button{
  font-size:10px;
  background:#fff;
  border-color:#e5ebf5;
  color:#8c9bb1;
  padding:5px 9px
}
.preset-strip button.active{
  border-color:#c9dcfa;
  background:#f5f9ff;
  color:#6186be
}
.preset-strip i{
  width:4px;
  height:4px;
  display:inline-block;
  border-radius:50%;
  background:#6cbaa2;
  margin-right:6px
}
.preset-strip .alarm{
  background:#e48d8d
}
.preset-strip .fault{
  background:#dcbb79
}
.register-tabs{
  display:flex;
  gap:18px;
  border-bottom:1px solid var(--border);
  padding:0 18px
}
.register-tabs button{
  font-size:11px;
  position:relative;
  border:0;
  border-radius:0;
  padding:11px 0;
  background:transparent;
  color:#9aa7ba
}
.register-tabs button.selected{
  color:#5282d7
}
.register-tabs button.selected:after{
  content:"";
  position:absolute;
  bottom:-1px;
  left:0;
  right:0;
  height:2px;
  background:#6490e1
}
.register-tabs small{
  font-size:8px;
  background:#f1f4f9;
  padding:2px 4px;
  border-radius:3px;
  margin-left:4px;
  color:#a2aec1
}
.register-tabs .selected small{
  background:#eaf1ff;
  color:#78a1e7
}
.editor-scroll{
  height:420px;
  min-height:320px;
  flex:1;
  overflow:auto;
  scrollbar-width:thin;
  scrollbar-color:#dce4ef transparent
}
.identity-editor{
  margin:14px 17px 0;
  background:#f9fbfe;
  border:1px solid #eaf0f8;
  border-radius:6px
}
.identity-editor>summary{
  padding:10px 12px;
  font-size:10px;
  color:#7f92af;
  list-style:none;
  display:flex;
  gap:8px;
  align-items:center
}
.identity-editor>summary:before{
  content:"›";
  font-size:15px;
  color:#93a8c8;
  transition:transform .15s
}
.identity-editor[open]>summary:before{
  transform:rotate(90deg)
}
.identity-editor>summary>span{
  margin-left:auto;
  font-size:9px;
  color:#b0bbcd
}
.identity-grid{
  padding:0 12px 12px;
  display:grid;
  grid-template-columns:repeat(2,minmax(0,1fr));
  gap:12px
}
.identity-grid label{
  display:flex;
  flex-direction:column;
  gap:6px;
  font-size:10px;
  color:#8c9cb3
}
.identity-grid input{
  width:100%;
  font-size:11px
}
.identity-grid small{
  font-size:8px;
  color:#a8b7ca
}
.table-toolbar{
  display:flex;
  justify-content:space-between;
  gap:10px;
  padding:14px 17px 11px;
  align-items:center;
  flex-wrap:wrap
}
.filter-chips{
  display:flex;
  gap:3px
}
.filter-chips button{
  font-size:9px;
  border:0;
  background:none;
  color:#a6b1c1;
  padding:5px 7px
}
.filter-chips .active{
  background:#f0f4fb;
  color:#6486b5;
  border-radius:4px
}
.search-field{
  display:flex;
  align-items:center;
  gap:4px;
  width:145px;
  border:1px solid #e8edf5;
  border-radius:5px;
  padding:0 8px;
  color:#a3b0c5
}
.search-field input{
  border:0;
  height:27px;
  font-size:9px;
  width:100%;
  padding:3px 0;
  box-shadow:none
}
.field-count{
  font-size:10px;
  color:#a6b1c2
}
.register-table{
  padding:0 17px 15px
}
.register-head,.register-row{
  display:grid;
  grid-template-columns:65px minmax(90px,1fr) minmax(120px,1.05fr) 40px;
  gap:9px;
  align-items:center
}
.register-head{
  background:#f7f9fc;
  color:#9ba9bf;
  font-size:9px;
  padding:10px 8px;
  border-radius:5px
}
.register-head span:last-child{
  text-align:right
}
.register-row{
  padding:10px 8px;
  border-bottom:1px solid #eef2f7;
  min-height:52px;
  font-size:10px
}
.register-row>code{
  font-size:10px;
  color:#9aadc8
}
.field-name{
  color:#687e9d;
  line-height:1.6
}
.register-row input,.register-row select{
  width:100%;
  height:30px;
  font-size:10px;
  border-color:#e5ebf3;
  color:#6982a3;
  padding:4px 7px
}
.register-row .register-hex{
  text-align:right;
  color:#a6b3c7;
  font-size:9px
}
.fault-trigger{
  border:1px solid #e5ebf3;
  border-radius:5px;
  min-width:0;
  width:100%;
  height:30px;
  display:flex;
  align-items:center;
  justify-content:space-between;
  gap:5px;
  padding:5px 7px;
  color:#6982a3;
  font-size:10px
}
.fault-trigger>span:first-child{
  overflow:hidden;
  white-space:nowrap;
  text-overflow:ellipsis
}
.fault-trigger[aria-expanded="true"]{
  border-color:#8cacf0
}
.fault-options{
  position:fixed;
  background:#fbfcff;
  padding:6px;
  border:1px solid #e5ebf3;
  border-radius:5px;
  margin:0;
  overflow-y:auto;
  box-shadow:0 6px 22px #354c7326
}
.fault-options label{
  display:flex;
  align-items:center;
  font-size:10px;
  color:#8194b0;
  line-height:1.6;
  padding:5px;
  cursor:pointer
}
.fault-options label:hover{
  background:#eef4ff;
  border-radius:3px
}
.fault-options input{
  width:12px;
  height:12px;
  margin-right:6px;
  accent-color:var(--blue)
}
.register-address small{
  display:block;
  font-size:8px;
  color:#a8b7cd;
  margin-top:3px
}
.ascii-row .field-name,.ascii-row .register-hex{
  overflow:hidden;
  white-space:nowrap;
  text-overflow:ellipsis
}
.ascii-row input{
  font-family:Consolas,"Microsoft YaHei",monospace
}
.switch-label{
  display:flex;
  align-items:center;
  gap:7px
}
.register-row .switch-label input{
  position:absolute;
  opacity:0;
  width:1px;
  height:1px
}
.switch-track{
  width:29px;
  height:16px;
  border-radius:20px;
  background:#dfe6f0;
  display:flex;
  align-items:center;
  padding:2px;
  transition:background .15s
}
.switch-track i{
  width:12px;
  height:12px;
  border-radius:50%;
  background:white;
  box-shadow:0 1px 3px #50658322;
  transition:transform .15s
}
.switch-label input:checked+.switch-track{
  background:#6797e5
}
.switch-label input:checked+.switch-track i{
  transform:translateX(13px)
}
.switch-label input:focus-visible+.switch-track{
  outline:2px solid #92b4ef;
  outline-offset:2px
}
.switch-label small{
  font-size:9px;
  color:#a0adc1
}
.editor-footer{
  display:flex;
  justify-content:space-between;
  align-items:center;
  gap:10px;
  border-top:1px solid var(--border);
  padding:15px 17px;
  margin-top:auto;
  background:#fefeff;
  border-radius:0 0 10px 10px
}
.editor-footer>span{
  font-size:9px;
  color:#a0aec2
}
.dot.amber{
  background:#daba7c
}
.editor-footer button{
  font-size:10px;
  padding:8px 11px
}
.editor-footer button>span{
  margin-left:12px
}
.inline-notice{
  font-size:10px;
  color:#a78a51;
  padding:10px 17px;
  line-height:1.6;
  background:#fffcf6
}
.empty{
  padding:30px 18px;
  color:#a1b0c5;
  font-size:11px;
  text-align:center
}
.preview-stack{
  display:flex;
  flex-direction:column;
  overflow:hidden
}
.packet-section{
  flex-shrink:0
}
.preview-stack .card-header{
  padding:18px 16px 14px
}
.preview-stack .card-title p{
  font-size:9px
}
.preview-picker{
  display:flex;
  align-items:center;
  justify-content:space-between;
  gap:8px;
  padding:0 16px 14px
}
.preview-picker select{
  font-size:10px;
  height:29px;
  min-width:0;
  flex:1
}
.local-chip{
  font-size:8px;
  padding:4px 5px;
  color:#8a9bb7;
  background:#f3f6fb;
  border-radius:4px;
  white-space:nowrap
}
.packet-body{
  padding:0 16px 15px
}
.packet-route{
  display:flex;
  align-items:center;
  gap:9px;
  padding:11px 12px;
  background:#f7f9fd;
  border:1px solid #ebf0f7;
  border-radius:6px;
  margin-bottom:17px;
  font-size:10px;
  color:#8297b8
}
.packet-route i{
  font-style:normal;
  color:#b4c3d8
}
.packet-route strong{
  font-weight:500;
  color:#617d9e
}
.packet-row>div{
  display:flex;
  align-items:center;
  gap:7px;
  color:#8294ae;
  font-size:10px
}
.frame-direction{
  font-size:8px;
  padding:3px 5px;
  border-radius:3px
}
.frame-direction.tx{
  color:#7898ce;
  background:#eff4fe
}
.frame-direction.rx{
  color:#6da38f;
  background:#edf7f3
}
.packet-row small{
  margin-left:auto;
  color:#acb7c8;
  font-size:8px
}
.packet-row>code{
  display:block;
  color:#7e95b7;
  font-size:11px;
  letter-spacing:.4px;
  line-height:1.9;
  margin-top:11px;
  overflow-wrap:anywhere;
  white-space:normal
}
.packet-divider{
  border-top:1px dashed #e7edf6;
  margin:15px 0
}
.packet-bottom{
  display:flex;
  align-items:center;
  justify-content:space-between;
  font-size:8px;
  color:#a5b3c8;
  margin-top:15px;
  gap:6px
}
.packet-bottom button{
  font-size:9px
}
.packet-topics{
  border-top:1px solid #edf2f7;
  padding-top:12px;
  margin-top:15px;
  display:grid;
  gap:7px
}
.packet-topics>div{
  display:flex;
  gap:6px;
  align-items:center
}
.packet-topics .tag.pub{
  margin-left:0
}
.packet-topics code{
  font-size:9px;
  color:#a1b0c6;
  overflow-wrap:anywhere;
  min-width:0
}
.activity-section{
  border-top:1px solid var(--border);
  display:flex;
  flex-direction:column;
  flex:1;
  min-height:215px
}
.activity-total{
  font-size:9px;
  color:#a9b3c5;
  border:1px solid #e7ecf4;
  border-radius:4px;
  padding:3px 6px
}
.activity-list{
  height:140px;
  flex:1;
  overflow:auto;
  scrollbar-width:thin;
  scrollbar-color:#e0e7f2 transparent;
  padding:0 16px
}
.activity-row{
  padding:11px 0;
  border-bottom:1px solid #f0f3f8
}
.activity-row>div{
  display:flex;
  gap:8px;
  align-items:center
}
.activity-row time{
  font-size:9px;
  font-family:Consolas,monospace;
  color:#b0bed1
}
.log-kind{
  font-size:8px;
  color:#90a4c2;
  background:#f3f6fa;
  border-radius:3px;
  padding:2px 4px
}
.activity-row p{
  font-size:10px;
  color:#95a6be;
  line-height:1.9;
  margin-top:6px;
  overflow-wrap:anywhere
}
.activity-footer{
  padding:13px 16px;
  color:#a9b5c7;
  font-size:9px;
  border-top:1px solid #f0f3f8;
  margin-top:8px
}
.page-footer{
  display:flex;
  justify-content:space-between;
  font-size:9px;
  color:#a9b4c4;
  padding:18px 2px 0
}
.page-footer>span:last-child{
  font-size:8px;
  letter-spacing:1px
}
::-webkit-scrollbar{
  width:5px;
  height:5px
}
::-webkit-scrollbar-thumb{
  background:#dce4ef;
  border-radius:6px
}
.editor-scroll{
  flex:1 1 0%;
  min-height:0
}
.activity-list{
  min-height:0
}
.preview-stack{
  min-height:0
}
.packet-section>.card-header{
  flex-wrap:wrap;
  gap:12px
}
.packet-section .preview-picker{
  padding:0;
  margin-left:auto;
  max-width:100%
}
.packet-section .preview-picker select{
  width:151px
}
.packet-section .preview-picker .local-chip{
  display:none
}
@media(min-width:1700px){
  .workspace-grid{
    grid-template-columns:240px minmax(470px,1fr) 355px;
    height:820px
  }
  .register-row{
    min-height:55px
  }
  .card-header{
    padding:20px
  }
  .register-head,.register-row{
    grid-template-columns:75px minmax(110px,1fr) minmax(140px,1.05fr) 45px
  }
}
@media(max-width:1430px){
  .workspace-grid{
    grid-template-columns:205px minmax(385px,1fr) 285px;
    gap:12px
  }
  .header-actions{
    gap:5px
  }
  .header-actions>select{
    width:155px
  }
  .header-actions button{
    font-size:10px;
    padding:6px 7px
  }
  .card-title p{
    font-size:9px
  }
  .card-header{
    padding:16px 14px
  }
  .register-head,.register-row{
    grid-template-columns:57px minmax(75px,1fr) minmax(106px,1fr) 34px;
    gap:7px
  }
  .summary-value{
    padding:0 9px
  }
  .summary-value strong{
    font-size:17px
  }
  .summary-value .state-value,.summary-value .draft-label{
    font-size:10px
  }
  .register-tabs{
    gap:14px
  }
  .device-tools{
    gap:4px;
    margin-left:10px;
    margin-right:10px
  }
  .device-tools button{
    padding:6px;
    font-size:9px
  }
  .register-table{
    padding-left:12px;
    padding-right:12px
  }
  .table-toolbar{
    padding-left:12px;
    padding-right:12px
  }
  .search-field{
    width:128px
  }
  .filter-chips button{
    padding:5px
  }
  .notice-label{
    display:none
  }
}
@media(max-width:1240px){
  .workspace-grid{
    grid-template-columns:210px minmax(0,1fr);
    grid-template-rows:780px auto;
    height:auto
  }
  .workspace-grid>.preview-stack{
    grid-column:1/-1;
    display:grid;
    grid-template-columns:1fr 1fr;
    height:auto
  }
  .activity-section{
    border-top:0;
    border-left:1px solid var(--border)
  }
  .activity-list{
    height:260px
  }
  .gateway-card>.card-header{
    flex-wrap:wrap
  }
  .header-actions{
    margin-left:auto
  }
  .page-title h1{
    font-size:22px
  }
  .gateway-config{
    grid-template-columns:minmax(200px,1.6fr) minmax(140px,1fr) 70px 110px;
    gap:10px
  }
  .editor-scroll{
    height:420px
  }
}
@media(max-width:680px){
  .page-metrics{
    gap:14px
  }
  .page-title p{
    max-width:270px;
    line-height:1.8
  }
  .page-title h1{
    font-size:20px;
    gap:7px
  }
  .page-title{
    gap:8px
  }
  .page-metrics strong{
    font-size:20px
  }
  .page-metrics>span{
    font-size:9px
  }
  .header-actions{
    flex-wrap:wrap;
    justify-content:flex-start;
    margin-left:0
  }
  .gateway-config{
    grid-template-columns:minmax(0,1fr) 80px
  }
  .gateway-config .broker-field{
    grid-column:1/-1
  }
  .gateway-config .qos-field{
    grid-column:2;
    grid-row:2
  }
  .gateway-config .run-button{
    grid-column:1/-1
  }
  .advanced-config{
    grid-template-columns:1fr
  }
  .gateway-footer{
    align-items:flex-start
  }
  .topic{
    gap:6px
  }
  .topic code{
    font-size:9px
  }
  .topic .tag.pub{
    margin-left:0
  }
  .workspace-heading small,.workspace-heading>span{
    display:none
  }
  .workspace-grid{
    grid-template-columns:minmax(0,1fr);
    grid-template-rows:none
  }
  .workspace-grid>.card{
    height:auto
  }
  .workspace-grid>.data-card{
    height:780px
  }
  .devices-card{
    padding-bottom:12px
  }
  .device-list-scroll{
    display:flex;
    gap:8px;
    max-height:150px;
    overflow:auto
  }
  .device-item{
    min-width:180px;
    margin-bottom:0
  }
  .route-box{
    display:flex;
    align-items:center;
    flex-wrap:wrap;
    gap:10px;
    margin-top:12px
  }
  .route-label{
    margin-bottom:0
  }
  .route-line,.route-box>small,.route-box>.unbind{
    display:none
  }
  .route-box .outline-button{
    width:auto;
    margin:0 0 0 auto
  }
  .binding-picker{
    width:100%
  }
  .list-note{
    margin:10px 16px
  }
  .list-footer{
    margin-top:0
  }
  .workspace-grid>.preview-stack{
    grid-column:auto;
    display:flex
  }
  .activity-section{
    border-left:0;
    border-top:1px solid var(--border)
  }
  .activity-list{
    height:200px;
    flex:auto
  }
  .data-summary{
    margin-left:12px;
    margin-right:12px
  }
  .summary-value{
    padding:0 8px
  }
  .summary-value strong{
    font-size:16px
  }
  .summary-value .state-value,.summary-value .draft-label{
    font-size:9px
  }
  .summary-value strong small{
    display:none
  }
  .editor-heading select{
    max-width:120px
  }
  .preset-strip{
    padding-left:12px;
    gap:5px
  }
  .preset-strip button{
    padding:5px 7px
  }
  .register-tabs{
    gap:16px;
    padding:0 12px
  }
  .register-tabs button{
    font-size:10px
  }
  .identity-grid{
    grid-template-columns:1fr
  }
  .identity-editor>summary>span{
    font-size:8px
  }
  .register-head,.register-row{
    grid-template-columns:52px minmax(66px,1fr) minmax(100px,1fr) 31px;
    gap:6px
  }
  .register-row{
    font-size:9px
  }
  .register-row>code{
    font-size:9px
  }
  .register-row input,.register-row select{
    font-size:9px;
    padding:4px
  }
  .editor-footer{
    gap:6px;
    padding:14px 12px
  }
  .editor-footer>span{
    font-size:8px
  }
  .editor-footer button{
    font-size:9px;
    padding:8px
  }
  .page-footer>span:last-child{
    display:none
  }
  .simulator-notice{
    font-size:10px;
    align-items:flex-start
  }
}


.early-workbench,.fault-options { --blue:#4179e8; --border:#e6ebf2; --muted:#8a96a9; color:#29364c; font-family:Inter,"Segoe UI","Microsoft YaHei",sans-serif; font-size:13px; }
.early-workbench { min-width:0; }
.workbench-title { font-size:20px; margin-bottom:5px; }
.runtime-feedback { padding:0 18px 12px; color:#7b879a; font-size:10px; line-height:1.8; }
.runtime-feedback .mqtt-error { color:#c14242; white-space:pre-wrap; overflow-wrap:anywhere; }
.encoding-note { color:#8794a7; font-size:10px; line-height:1.8; margin-top:10px; }
.preview-controls { display:flex; flex-wrap:wrap; justify-content:space-between; align-items:center; gap:8px; margin:4px 0 12px; color:#8794a7; font-size:10px; }
.preview-controls label { display:flex; align-items:center; gap:6px; }
.preview-controls select { height:28px; padding:3px 5px; font-size:10px; }
.preview-controls button { padding:5px 7px; font-size:10px; }
.packet-body { max-height:500px; overflow:auto; }
.gateway-footer { flex-wrap:wrap; }
.gateway-footer .topic { flex:1; min-width:0; flex-wrap:wrap; overflow-wrap:anywhere; }
.run-button { min-width:130px; }
.gateway-config { grid-template-columns:minmax(160px,1.8fr) minmax(120px,1fr) 70px 140px; }
.packet-route,.packet-topics code { overflow-wrap:anywhere; }
.activity-section { min-height:180px; }
@media (max-width:1240px) and (min-width:681px) {
  .workspace-grid>.preview-stack { display:flex; height:780px; }
  .packet-section { flex-shrink:0; }
  .activity-section { border-left:0; border-top:1px solid var(--border); }
  .activity-list { height:auto; }
}
@media (max-width:680px) {
  .gateway-config { grid-template-columns:minmax(0,1fr) minmax(0,1fr); }
  .gateway-config .broker-field { grid-column:1/-1; }
  .gateway-config .run-button { min-width:0; }
  .page-metrics { gap:10px; }
  .page-title { align-items:flex-start; }
  .header-actions { flex-wrap:wrap; }
  .packet-section { flex-shrink:1; }
}
</style>
