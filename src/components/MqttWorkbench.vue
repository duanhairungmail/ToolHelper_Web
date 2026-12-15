<script setup>
import { computed, ref, watch, onMounted, onBeforeUnmount } from 'vue'
import Icon from './ApiValidationIcon.vue'
import EarlyEditor from './EarlyModbusMqttTool.vue'
import MeterEditor from './MeterIoMqttTool.vue'
import ModuleArt from './MqttModuleDetail.vue'
import Detector from './MqttDetectorArt.vue'
import { useEarlyModbusMqtt } from '../composables/useEarlyModbusMqtt.js'
import { useMqttModbusSession } from '../composables/useMqttModbusSession.js'
import { useEarlyProtocolWorkbench, registerAddress as addr } from '../composables/useEarlyProtocolWorkbench.js'
import { useMeterIoWorkbench } from '../composables/useMeterIoWorkbench.js'
import { useMqttNavigation, labels, fixedTopics, sessionLabel } from '../composables/useMqttNavigation.js'
import { previewFrame, status, states, tabs } from '../utils/earlyProtocolPreview.js'
import '../assets/styles/mqtt-workbench.css'

const props = defineProps({ toolId: String })
const early = computed(() => props.toolId === 'early-modbus-mqtt')
// 两个工具共享唯一的轮询、心跳与草稿，切页只更换编辑器。
const editor = useEarlyModbusMqtt()
const runtime = useMqttModbusSession(editor)
const { active, ready, busy, error, refresh, username, password, meterSupported, ioSupported } = runtime
const work = useEarlyProtocolWorkbench(editor, runtime)
const lab = useMeterIoWorkbench(editor, runtime)
const { title, currentKind, currentEntity, choices, pickEntity, followGateway, entityName, routeGateway,
  routeName, destination, otherPage } = useMqttNavigation(early, editor, lab, work)
const { tab, bindings, activeMeter, gatewayType, io, validationError, ioPreviewMode } = lab
const fixed = computed(() => fixedTopics[currentKind.value])
const target = computed({
  get: () => early.value ? work.bindingTarget.value : lab.bindingTarget.value,
  set: key => { (early.value ? work : lab).bindingTarget.value = key }
})
const compatible = key => !!key && (early.value ? work.compatible(key) : lab.compatible(key))
const replacing = computed(() => !early.value && tab.value === 'meter' ? editor.gatewayDeviceCount(target.value) : 0)
const gatewaySummary = g => {
  const type = gatewayType(g.key)
  return type ? labels[type] + ' · ' + lab.deviceCount(g.key) + ' 台' : '空闲'
}
const { gateways, activeGateway: gateway, selectedGatewayKey, gatewayDevices, devices, activeDevice: device,
  selectGateway, deviceGateway, deviceDownTopic, deviceUpTopic, deviceAlarm, temperature,
  dataTab, numberRange, addLog: record, logs, previewCount, interval, running, togglePreview, runtimeSessions } = editor
const { locked, canConnect, boundName, displayName, removeGateway, addDevice,
  removeDevice, chooseDevice, toggleRun, apply } = work

const view = ref(''), modal = ref(), toast = ref(''), warning = ref('')
const settings = ref({}), identity = ref({}), filter = ref('all'), selectedRow = ref(null)
const expanded = ref(false)
const titles = { config: 'MQTT 连接配置', device: '编辑设备', bind: '绑定网关', logs: '模拟活动',
  packet: '报文详情', remove: '删除设备', removeGateway: '删除网关', timer: '自动预览' }
const shown = computed(() => devices.value.filter(d => filter.value === 'all' || status(d) === filter.value))
const deviceGroups = computed(() => [
  ...gateways.value.map(g => ({ name: displayName(g), key: g.key })),
  { name: '未绑定', key: '' }
].map(group => ({ ...group, items: shown.value.filter(d => d.gatewayKey === group.key) }))
  .filter(group => group.items.length))
const sessionsByKey = computed(() => new Map(runtimeSessions.value.map(s => [s.gateway.key, s])))
const runningCount = computed(() => runtimeSessions.value.filter(s => s.state === 'RUNNING').length)
const unsupported = computed(() => ready.value && (
  (currentKind.value === 'io' && !ioSupported.value) || (currentKind.value === 'meter' && !meterSupported.value)))
const disabled = computed(() => busy.value || (!active.value && (!ready.value || unsupported.value
  || (early.value ? !canConnect.value : !currentKind.value))))
const gatewayList = ref()
// 新增、改绑或切换设备后，仅滚动网关列表，不改变整页位置。
function revealGateway() {
  const list = gatewayList.value
  const card = list?.querySelector('[aria-pressed="true"]')
  if (!card || list.scrollHeight <= list.clientHeight) return
  const bottom = card.offsetTop + card.offsetHeight
  if (card.offsetTop < list.scrollTop) list.scrollTop = card.offsetTop
  else if (bottom > list.scrollTop + list.clientHeight) list.scrollTop = bottom - list.clientHeight
}
onMounted(revealGateway)
watch([early, selectedGatewayKey, () => gateways.value.length], revealGateway, { flush: 'post' })
const state = computed(() => device.value && status(device.value))
const currentTab = computed(() => tabs[dataTab.value])
const range = computed(() => {
  const row = selectedRow.value
  return row ? [row.address, row.count || 1] : [1, dataTab.value === 'input' ? 22 : currentTab.value.count]
})
const frame = computed(() => {
  if (early.value) return device.value && previewFrame(device.value, dataTab.value, ...range.value)
  if (validationError.value) return null
  return { query: lab.frame.value.request, response: lab.frame.value.response }
})
const frameInfo = computed(() => !early.value ? lab.frame.value.label : 'FC 0' + currentTab.value.fc + ' · ' + addr(range.value[0]) + ' · ' + range.value[1] + ' 项')
const packets = computed(() => frame.value ? [
  ['下行查询', frame.value.query, 'sub'], ['设备应答', frame.value.response, 'pub']
] : [])
const lockMessage = computed(() => !ready.value ? '等待同步 MQTT 会话，暂时无法修改网关和绑定。'
  : busy.value ? '正在更新 MQTT 会话…' : '请先停止所有网关，再调整设备和绑定。')
let timer
function notify(text) {
  clearTimeout(timer)
  toast.value = text
  timer = setTimeout(() => { toast.value = '' }, 2600)
}
onBeforeUnmount(() => clearTimeout(timer))
function close() { view.value = '' }
function show(name) {
  warning.value = ''
  toast.value = ''
  if (name === 'config') {
    settings.value = { ...gateway.value, username: username.value, password: password.value }
    expanded.value = false
  }
  if (name === 'device') {
    const { name: label, address, modelId } = device.value
    identity.value = { name: label, address, modelId }
  }
  if (name === 'bind') {
    const picker = early.value ? work : lab
    picker.openBinding()
    if (!currentKind.value) target.value = selectedGatewayKey.value
    else if (!routeGateway.value) {
      const empty = gateways.value.find(g => !gatewayType(g.key))
      target.value = empty?.key || gateways.value.find(g => compatible(g.key) && gatewayType(g.key) !== 'early')?.key || target.value
    }
  }
  view.value = name
  if (!modal.value.open) modal.value.showModal()
}
watch(view, name => {
  if (!name) {
    modal.value.close()
    settings.value = {}
  }
}, { flush: 'post' })
watch(early, () => {
  close()
  selectedRow.value = null
  filter.value = 'all'
  editor.stopPreview()
  username.value = ''
  password.value = ''
  toast.value = ''
})
watch(locked, value => {
  if (value && ['bind', 'device', 'remove', 'removeGateway'].includes(view.value)) close()
})
watch(state, value => {
  if (filter.value !== 'all' && value !== filter.value) filter.value = 'all'
})
function switchGateway(target) {
  // 选择未绑定的电表或模块不会改变网关，再点当前网关也应回到它绑定的设备。
  if (!early.value && selectedGatewayKey.value === target.key) return followGateway(target.key)
  if (!early.value || ['meter', 'io'].includes(gatewayType(target.key))) {
    selectedGatewayKey.value = target.key
    return
  }
  if (device.value?.gatewayKey === target.key) {
    selectedGatewayKey.value = target.key
    return
  }
  const match = shown.value.find(d => d.gatewayKey === target.key)
  if (match) chooseDevice(match.id)
  else {
    filter.value = 'all'
    selectGateway(target)
  }
}
function filterDevices(key) {
  filter.value = filter.value === key ? 'all' : key
  if (!shown.value.length) {
    notify('暂无' + states[key][0] + '设备')
    filter.value = 'all'
  } else if (!shown.value.includes(device.value)) chooseDevice(shown.value[0].id)
}
function newGateway(copy) {
  work.addGateway(copy)
  filter.value = 'all'
  show('config')
}
function saveConfig() {
  if (!ready.value || busy.value || active.value) return
  const { gatewayId, brokerUrl, clientId, qos, downTopic, upTopic } = settings.value
  if (!/^(mqtt|tcp):\/\/[^/\s@?#]+$/.test(brokerUrl)) {
    warning.value = '请填写 mqtt:// 或 tcp:// 开头的 Broker 地址，认证信息请在高级配置填写。'
    return
  }
  Object.assign(gateway.value, { gatewayId, brokerUrl, clientId, qos, downTopic, upTopic })
  // 认证信息只交给当前会话，不写入可复制的网关草稿。
  username.value = settings.value.username
  password.value = settings.value.password
  record('配置', gateway.value.name + ' 的本地参数已更新')
  close()
}
function saveDevice() {
  if (locked.value || !device.value) return
  const { name, modelId, address } = identity.value
  editor.updateAddress(device.value, address)
  if (device.value.address !== address) {
    warning.value = '从站地址已占用，请选择其他地址'
    return
  }
  Object.assign(device.value, { name, modelId })
  record('编辑', '已更新 ' + name + ' 的设备信息')
  close()
}
function confirmBinding() {
  if (!compatible(target.value) || locked.value) return
  const picker = early.value ? work : lab
  picker.bind()
  if (routeGateway.value?.key === target.value) {
    selectedGatewayKey.value = target.value
    close()
    notify(entityName.value + ' 已绑定' + routeName.value)
  }
  else warning.value = logs.value[0].message
}
function createDevice(copy) {
  filter.value = 'all'
  addDevice(copy)
}
async function startStop() {
  if (disabled.value || otherPage.value) return
  if (!active.value && !gateway.value.brokerUrl) return show('config')
  if (!active.value && early.value && !validGatewayData(gateway.value.key)) return
  if (early.value) await toggleRun()
  else await lab.toggleRun()
}
function deleteGateway() {
  const key = gateway.value.key
  removeGateway()
  if (gateways.value.some(g => g.key === key)) return notify(logs.value[0].message)
  filter.value = 'all'
  close()
}
function validGatewayData(key) {
  for (const d of devices.value.filter(d => d.gatewayKey === key)) {
    for (const tab of ['input', 'holding']) {
      const index = d[tabs[tab].key].findIndex((value, i) => {
        const [min, max] = numberRange(tab, i + 1)
        return !Number.isInteger(value) || value < min || value > max
      })
      if (index >= 0) {
        notify(d.name + ' ' + tabs[tab].name + ' ' + addr(index + 1) + ' 数值无效')
        return false
      }
    }
  }
  return true
}
function manualPreview() {
  if (!frame.value) return
  previewCount.value++
  record('预览', entityName.value + ' · ' + frameInfo.value + ' · ' + frame.value.response)
  notify('已记录本地应答')
}
async function copyText(text) {
  try {
    await navigator.clipboard.writeText(text)
    notify('已复制到剪贴板')
  } catch {
    warning.value = '请选中报文手动复制'
  }
}
</script>

<template>
  <div class="mqtt-workbench">
    <div class="title line">
      <h1>{{ title }}</h1>
      <div class="actions line push">
        <button :disabled="busy" @click="show('config')"><Icon name="sliders"/>网关配置</button>
        <RouterLink v-if="otherPage" class="jump line" :to="destination">前往{{ labels[currentKind] }}模拟 <Icon name="chevron"/></RouterLink>
        <button v-else :class="active ? 'danger' : 'primary'" :disabled="disabled"
          :title="!currentKind ? '请先为网关绑定设备' : active ? '断开 MQTT 会话' : '连接 MQTT，收到查询后自动应答'" @click="startStop">
          <Icon :name="active ? 'stop' : 'play'" :size="14"/>{{ active ? '停止模拟' : '开始模拟' }} · {{ displayName(gateway) }}
        </button>
      </div>
    </div>

    <section class="summary sheet">
      <div v-if="early" class="overview">
        <div class="line"><h2>设备概览</h2><span class="subdued">{{ devices.length - editor.unboundDevices.value.length }} 台已绑定</span>
          <button v-if="editor.unboundDevices.value.length" class="text fault" @click="chooseDevice(editor.unboundDevices.value[0].id); filter='all'">
            {{ editor.unboundDevices.value.length }} 台未绑定 <Icon name="chevron" :size="13"/>
          </button></div>
        <div class="stats">
          <button v-for="([label, icon], key) in states" :key="key" :class="['stat',key]" :aria-pressed="filter === key" @click="filterDevices(key)">
            <span class="line"><Icon :name="icon" :size="15"/>{{ label }}</span>
            <b>{{ key === 'all' ? devices.length : devices.filter(d => status(d) === key).length }}</b>
          </button>
        </div>
      </div>
      <div v-else class="overview">
        <div class="line"><h2>模拟设备</h2><span class="subdued">{{ Object.values(bindings).filter(Boolean).length }} / 3 台已绑定</span></div>
        <div class="entity-list">
          <button v-for="item in choices" :key="item.key" :aria-pressed="currentEntity === item.key" @click="pickEntity(item.key)">
            <span class="line"><Icon :name="item.key === 'io' ? 'network' : 'pulse'" :size="16"/>{{ item.name }}</span>
            <code>{{ item.model }}</code>
            <small :class="{fault:!bindings[item.key]}">{{ work.namedGateway(bindings[item.key]) }}</small>
          </button>
        </div>
      </div>
      <div class="distribution">
        <div class="line"><h2>模拟网关</h2><span class="subdued">{{ gateways.length }} 个网关 · {{ runningCount }} 个运行中</span>
          <button class="text push" :disabled="locked || gateways.length >= 8" @click="newGateway(false)"><Icon name="plus" :size="14"/>添加网关</button>
        </div>
        <div ref="gatewayList" class="gateway-list" :class="{scrollable: gateways.length > 4}" role="group" aria-label="模拟网关">
          <button v-for="g in gateways" :key="g.key" class="gateway-card" :aria-pressed="g.key === selectedGatewayKey"
            :title="g.gatewayId" @click="switchGateway(g)">
            <Icon name="network" :size="20"/>
            <span class="gateway-name">{{ displayName(g) }}<small>{{ gatewaySummary(g) }}</small></span>
            <span class="gateway-state line push" :class="{normal:sessionsByKey.get(g.key)?.state === 'RUNNING'}">
              <i class="dot" :class="{online:sessionsByKey.get(g.key)?.state === 'RUNNING'}"></i>{{ sessionLabel(sessionsByKey.get(g.key)?.state) }}
            </span>
          </button>
        </div>
      </div>
    </section>

    <div v-if="locked || error || unsupported" class="running line" role="status">
      <Icon :name="error ? 'fail' : 'lock'"/>
      <span v-if="locked">{{ lockMessage }}</span>
      <span v-if="error || active?.error" class="fail">{{ error || active.error }}</span>
      <span v-if="unsupported" class="fail">当前服务不支持{{ labels[currentKind] }}模拟，请更新 Java 服务。</span>
      <button class="push text" :disabled="busy" @click="refresh"><Icon name="refresh"/>刷新会话</button>
    </div>
    <div class="content-grid">
      <EarlyEditor v-if="early" :editor="editor" :work="work" :device-groups="deviceGroups" :state="state"
        :lock-message="lockMessage" v-model:selected-row="selectedRow" v-model:filter="filter"
        @show="show" @create="createDevice" @apply="validGatewayData(deviceGateway.key) && apply()"/>
      <MeterEditor v-else :lab="lab" :runtime="runtime" :route-name="routeName" @bind="show('bind')" @apply="lab.apply"/>
      <aside>
        <ModuleArt v-if="!early" :lab="lab" :route-name="routeName" :topics="fixedTopics[tab]" @bind="show('bind')"/>
        <section class="sheet detail-card" v-else-if="device">
          <div class="line">
            <h2><Icon name="server" :size="18"/>设备详情</h2>
            <span class="line badge" :class="state"><i></i>{{ state === 'alarm' ? deviceAlarm : states[state][0] }}</span>
          </div>
          <div class="identity line">
            <div>
              <h3>{{ device.name }}</h3>
              <div class="subdued">{{ device.modelId }} · 地址 {{ device.address }}</div>
              <button class="text" :disabled="locked" @click="show('bind')"><Icon name="link" :size="14"/>{{ boundName }}<Icon name="chevron" :size="13"/></button>
            </div>
            <Detector :state="state" class="detector push"/>
          </div>
          <dl>
            <div><dt>烟雾曲线值</dt><dd>{{ device.inputRegisters[0] }}</dd></div>
            <div><dt>温度</dt><dd>{{ temperature }}</dd></div>
            <div><dt>湿度</dt><dd>{{ device.inputRegisters[15]/100 }} %</dd></div>
            <div><dt>电压</dt><dd>{{ device.inputRegisters[16]/100 }} V</dd></div>
          </dl>
          <div class="topics">
            <div class="line"><b class="sub">SUB</b><code>{{ deviceDownTopic || '未绑定网关' }}</code></div>
            <div class="line"><b class="pub">PUB</b><code>{{ deviceUpTopic || '未绑定网关' }}</code></div>
          </div>
        </section>

        <section class="sheet preview" v-if="!early || device">
          <div class="line"><h2><Icon name="code" :size="19"/>报文预览</h2>
            <button class="text push" v-if="early && selectedRow" @click="selectedRow = null">恢复整段</button>
            <button class="icon" :class="{push:!early || !selectedRow}" aria-label="放大报文" title="查看报文详情" @click="show('packet')"><Icon name="expand"/></button>
          </div>
          <select v-if="!early && tab === 'io'" class="preview-mode" v-model="ioPreviewMode" aria-label="预览指令">
            <option value="outputs">FC01 · 读取输出</option><option value="inputs">FC02 · 读取输入</option>
            <option value="single">FC05 · 单路输出</option><option value="allOn">FC0F · 全部闭合</option><option value="allOff">FC0F · 全部断开</option>
          </select>
          <div class="line frame-meta"><span>{{ frameInfo }}</span><span class="push">CRC16</span></div>
          <div class="frame" v-for="[name, data, direction] in packets" :key="name">
            <div class="line"><b :class="direction">{{ name }}</b><small class="subdued push">{{ data.split(' ').length }} B</small></div>
            <code>{{ data }}</code>
          </div>
          <p v-if="!frame" class="fail">{{ early ? '请检查当前范围的寄存器数值。' : validationError }}</p>
          <div class="line preview-actions">
            <span v-if="!early" class="subdued">本地草稿 · 未发送</span>
            <button v-else class="text" @click="show('timer')"><Icon name="clock" :size="15"/>{{ running ? '预览中 · ' + interval / 1000 + ' 秒' : '自动预览' }}</button>
            <button class="push" :disabled="!frame" @click="manualPreview">预览应答</button>
          </div>
        </section>
        <section class="sheet activity">
          <div class="line"><h2><Icon name="pulse" :size="18"/>模拟活动</h2>
            <button class="text push" @click="show('logs')">全部记录 <Icon name="chevron" :size="14"/></button>
          </div>
          <p v-if="active" class="subdued traffic">{{ displayName(gateway) }} · v{{ active.version }} · 收到 {{ active.received || 0 }} · 发布 {{ active.published || 0 }} · 过滤 {{ active.filtered || 0 }} · 丢弃 {{ active.dropped || 0 }}</p>
          <ul><li v-for="(log,i) in logs.slice(0,3)" :key="i" class="line"><time>{{ log.time.slice(0,8) }}</time><span :title="log.message">{{ log.message }}</span></li></ul>
        </section>
      </aside>
    </div>
    <dialog ref="modal" aria-labelledby="dialog-title" @cancel.prevent="close" @click.self="close">
      <div class="dialog-body">
        <div class="line"><h2 id="dialog-title">{{ titles[view] }}</h2><button class="icon push" aria-label="关闭" @click="close"><Icon name="close" :size="19"/></button></div>
        <form v-if="view === 'config'" @submit.prevent="saveConfig" autocomplete="off">
          <div class="line manage">
            <select aria-label="配置网关" :value="selectedGatewayKey" @change="switchGateway(gateways.find(g => g.key === $event.target.value)); show('config'); filter = 'all'">
              <option v-for="g in gateways" :key="g.key" :value="g.key">{{ displayName(g) }} · {{ gatewaySummary(g) }}</option>
            </select>
            <button type="button" :disabled="locked || gateways.length >= 8" @click="newGateway(false)">添加网关</button>
            <button type="button" :disabled="locked || gateways.length >= 8" @click="newGateway(true)">复制当前</button>
            <button type="button" class="danger" :disabled="locked || gateways.length < 2" @click="show('removeGateway')">删除</button>
          </div>
          <p v-if="active">请先停止该网关，再修改连接配置。</p>
          <fieldset :disabled="!!active || !ready || busy" class="form-grid">
            <label class="wide">Broker 地址<input v-model.trim="settings.brokerUrl" placeholder="tcp://127.0.0.1:1883" required></label>
            <label>网关 ID<input v-model.trim="settings.gatewayId" required></label>
            <label>QoS<select v-model="settings.qos"><option>0</option><option>1</option><option>2</option></select></label>
            <template v-if="fixed">
              <label class="wide">固定订阅主题 · SUB<input readonly :value="fixed.sub"></label>
              <label class="wide">固定发布主题 · PUB<input readonly :value="fixed.pub"></label>
            </template>
            <template v-else>
            <label class="wide">下行订阅主题 · SUB<input v-model.trim="settings.downTopic" :placeholder="'firetopic/' + settings.gatewayId + '/down'"></label>
            <label class="wide">上行发布主题 · PUB<input v-model.trim="settings.upTopic" :placeholder="'firetopic/' + settings.gatewayId + '/up'"></label>
            </template>
            <button type="button" class="text" @click="expanded = !expanded">{{ expanded ? '收起' : '展开' }}高级配置<Icon name="down"/></button>
            <template v-if="expanded">
              <label class="wide">Client ID<input v-model.trim="settings.clientId" placeholder="留空自动生成"></label>
              <label>用户名<input v-model="settings.username" placeholder="可选" autocomplete="off"></label>
              <label>密码<input v-model="settings.password" type="password" autocomplete="new-password" placeholder="连接或切换网关后清空"></label>
            </template>
          </fieldset>
          <p class="subdued">{{ fixed ? '当前设备使用固定主题。' : '主题留空时根据网关 ID 生成。' }}保存后点击“开始模拟”连接 MQTT，收到查询后自动应答。</p>
          <div class="line end"><button type="button" class="push" @click="close">关闭</button><button class="primary" :disabled="!!active || !ready || busy">保存配置</button></div>
        </form>
        <form v-if="view === 'device'" @submit.prevent="saveDevice">
          <div class="form-grid">
            <label class="wide">设备名称<input v-model.trim="identity.name" required></label>
            <label>设备标识<input v-model.trim="identity.modelId" required></label>
            <label>从站地址<input type="number" v-model.number="identity.address" min="1" max="247" required></label>
          </div>
          <div class="line end"><button type="button" class="push" @click="close">取消</button><button class="primary">保存设备</button></div>
        </form>
        <template v-if="view === 'bind' && (!early || device)">
          <p>{{ entityName }} · 从站地址 {{ early ? device.address : tab === 'io' ? io.address : activeMeter.address }} · {{ routeName }}</p>
          <label v-for="g in gateways" :key="g.key" class="line choice">
            <input type="radio" v-model="target" :disabled="!compatible(g.key)" :value="g.key" name="binding">
            <span>{{ displayName(g) }} · {{ gatewaySummary(g) }}<code>{{ !compatible(g.key) ? '不可混绑' : !early && gatewayType(g.key) === 'early' ? '将解除原设备绑定' : g.brokerUrl || '未配置 Broker' }}</code></span>
            <small class="push subdued">{{ g.gatewayId }}</small>
          </label>
          <p v-if="early" class="subdued">极早期设备可共用网关，地址冲突时自动分配空闲地址。电表和 I/O 网关不可混绑。</p>
          <p v-else-if="tab === 'io'" class="subdued">I/O 独占网关。更换绑定前，请先准备一个空闲网关。</p>
          <p v-else-if="replacing" class="replace-note">确认后将解除 {{ replacing }} 台极早期设备的绑定，保留设备数据。可在极早期页面重新绑定。</p>
          <p v-else class="subdued">两块电表可以共用网关，也可分别绑定。I/O 网关不可选。</p>
          <div class="line end"><button v-if="routeGateway" class="danger" @click="(early ? work : lab).unbind(); close()">解除绑定</button>
            <button class="push" @click="close">取消</button><button class="primary" :disabled="!compatible(target) || locked" @click="confirmBinding">{{ replacing ? '确认替换绑定' : '确认绑定' }}</button>
          </div>
        </template>
        <template v-if="view === 'remove' || view === 'removeGateway'">
          <p v-if="view === 'remove' && device">从设备列表移除 {{ device.name }} 和它的草稿？</p>
          <p v-else>删除 {{ gateway.name }}？{{ fixed ? '将解除该网关的设备绑定，保留数据。' : gatewayDevices.length ? '该网关下的极早期设备将迁移到其他可用网关。' : '' }}</p>
          <div class="line end"><button class="push" @click="close">取消</button>
            <button class="danger" @click="view === 'remove' ? (removeDevice(), filter = 'all', close()) : deleteGateway()">确认删除</button>
          </div>
        </template>
        <template v-if="view === 'logs'">
          <p>本地预览 {{ previewCount }} 次 · 最多保留 30 条活动。离开两个模拟工具后，服务将在 60 秒内回收会话。</p>
          <ul class="full-logs"><li class="line" v-for="(log,i) in logs" :key="i"><time>{{ log.time.slice(0,8) }}</time><b>{{ log.kind }}</b><span>{{ log.message }}</span></li></ul>
        </template>
        <template v-if="view === 'packet'">
          <p>{{ entityName }} · {{ frameInfo }} · CRC16 低字节在前</p>
          <div v-for="[name, data, direction] in packets" :key="name" class="frame">
            <div class="line"><b :class="direction">{{ name }}</b><button class="icon push" :aria-label="'复制' + name" @click="copyText(data)"><Icon name="copy"/></button></div>
            <code>{{ data }}</code>
          </div>
          <p v-if="!frame">请检查寄存器数值。</p>
        </template>
        <template v-if="view === 'timer'">
          <p>按间隔预览{{ displayName(gateway) }}下的 {{ gatewayDevices.length }} 台设备。切换网关后跟随当前选择，结果写入模拟活动。</p>
          <label class="line">预览间隔<select v-model="interval"><option v-for="n in [1,2,5]" :key="n" :value="String(n*1000)">{{ n }} 秒</option></select></label>
          <div class="line end"><button class="push" @click="close">关闭</button><button class="primary" :disabled="!gatewayDevices.length && !running" @click="togglePreview(); close()">{{ running ? '停止自动预览' : '开启自动预览' }}</button></div>
        </template>
        <p v-if="warning" class="fail" role="alert">{{ warning }}</p>
        <div v-if="toast" role="status" class="ok">{{ toast }}</div>
      </div>
    </dialog>
    <div class="toast" role="status" v-if="toast && !view">{{ toast }}</div>
  </div>
</template>
