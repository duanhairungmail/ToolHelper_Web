<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import Icon from './ApiValidationIcon.vue'
import { registerAddress as addr, registerHex as hex } from '../composables/useEarlyProtocolWorkbench.js'
import { states, tabs } from '../utils/earlyProtocolPreview.js'

const props = defineProps({ editor: Object, work: Object, deviceGroups: Array, lockMessage: String, state: String })
const emit = defineEmits(['show', 'create', 'apply'])
const selectedRow = defineModel('selectedRow')
const filter = defineModel('filter')
const { activeGateway: gateway, activeDevice: device, devices, deviceGateway, templates, setTemplate,
  dataTab, fieldOptions, numberRange, faultSummary, faultOptions, updateFault, isFaultSelected, updateVersion } = props.editor
const { locked, canAddDevice, canApply, deviceSession, dirty, boundName, displayName, chooseDevice,
  setTab, search, section, filteredRows, selectedRegisters, groupedHex } = props.work
const scroller = ref(), faultMenu = ref(), faultStyle = ref({})
const currentTab = computed(() => tabs[dataTab.value])
function resetRange() {
  selectedRow.value = null
  scroller.value?.scrollTo(0, 0)
}
watch([dataTab, search, section, () => device.value?.id], resetRange)

// 故障多选使用独立浮层，展开时不影响表格行高。
let faultAnchor
function openFault(event) {
  faultAnchor = event.currentTarget
  positionFault()
}
function positionFault() {
  const rect = faultAnchor.getBoundingClientRect()
  if (rect.bottom < 0 || rect.top > innerHeight) return hideFault()
  const below = innerHeight - rect.bottom - 10
  const above = rect.top - 10
  const up = below < 300 && above > below
  faultStyle.value = { left: Math.max(8, Math.min(document.documentElement.clientWidth - 258, rect.left)) + 'px',
    [up ? 'bottom' : 'top']: (up ? innerHeight - rect.top + 4 : rect.bottom + 4) + 'px',
    maxHeight: Math.min(315, up ? above : below) + 'px' }
}
function followFault() {
  if (faultMenu.value?.matches(':popover-open')) positionFault()
}
function hideFault() {
  if (faultMenu.value?.matches(':popover-open')) faultMenu.value.hidePopover()
}
window.addEventListener('resize', hideFault)
window.addEventListener('scroll', followFault, true)
onBeforeUnmount(() => {
  window.removeEventListener('resize', hideFault)
  window.removeEventListener('scroll', followFault, true)
})

</script>

<template>
  <section class="sheet results">
    <header class="line editor-head">
      <h2><Icon name="list" :size="18"/>设备数据编辑</h2>
      <select aria-label="选择编辑设备" :value="device?.id || ''" @change="chooseDevice($event.target.value)">
        <option value="" disabled>选择设备</option>
        <optgroup v-for="group in deviceGroups" :key="group.key" :label="group.name">
          <option v-for="d in group.items" :key="d.id" :value="d.id">{{ d.name }}</option>
        </optgroup>
      </select>
      <span v-if="device && !deviceGateway" class="badge fault detached">未绑定</span>
      <div class="line push editor-actions">
        <button class="text" :title="locked ? lockMessage : '添加到' + displayName(gateway)" :disabled="!canAddDevice" @click="emit('create', false)"><Icon name="plus" :size="15"/>添加设备</button>
        <button :disabled="locked || !device" @click="emit('show', 'bind')"><Icon name="link"/>绑定网关</button>
        <button class="icon" aria-label="编辑设备" title="编辑设备" :disabled="locked || !device" @click="emit('show', 'device')"><Icon name="edit"/></button>
        <button class="icon" aria-label="复制设备" title="复制设备" :disabled="!canAddDevice || !device" @click="emit('create', true)"><Icon name="copy"/></button>
        <button class="icon" aria-label="删除设备" title="删除设备" :disabled="locked || !device || devices.length < 2" @click="emit('show', 'remove')"><Icon name="clear"/></button>
      </div>
    </header>
    <template v-if="device">
      <div class="presets line">
        <span>场景模板</span>
        <button v-for="(label, key) in templates" :key="key" :aria-pressed="state === key" :class="key"
          @click="setTemplate(key); filter = 'all'; setTab('input'); resetRange()">
          <Icon :name="states[key][1]" :size="15"/>{{ label }}
        </button>
      </div>
      <div class="line tabbar">
        <button v-for="(item,key) in tabs" :key="key" :aria-pressed="dataTab === key" @click="setTab(key)">
          {{ item.name }}<small>{{ item.count }}</small>
        </button>
      </div>
      <div class="line tools">
        <label class="search"><Icon name="search"/><input type="search" v-model.trim="search" placeholder="搜索字段名称或协议地址" aria-label="搜索协议字段"></label>
        <select v-if="dataTab === 'input'" v-model="section" aria-label="筛选字段">
          <option value="all">全部字段</option><option value="status">状态与测量</option><option value="info">设备信息</option>
        </select>
        <span class="subdued" v-else>FC 0{{ currentTab.fc }}</span>
      </div>
      <div class="scroll" ref="scroller" @scroll="hideFault">
        <table class="data">
          <thead><tr><th>协议地址</th><th>字段名称</th><th>{{ dataTab === 'coils' ? '开关状态' : '模拟值' }}</th><th>HEX</th></tr></thead>
          <tbody>
            <tr v-for="row in filteredRows" :key="dataTab + row.address" :class="{picked:selectedRow?.address === row.address}"
              @click="selectedRow = row" @focusin="selectedRow = row">
              <td><button class="plain" :title="'预览 ' + row.name" @click="selectedRow = row"><code>{{ addr(row.address) }}<template v-if="row.field">–{{ addr(row.endAddress) }}</template></code></button></td>
              <td>{{ row.name }}</td>
              <td>
                <button v-if="dataTab === 'coils'" class="plain switch" role="switch" :aria-checked="row.value" :aria-label="row.name"
                  @click="device.coils[row.address - 1] = !row.value"><i></i>{{ row.value ? '开启' : '关闭' }}</button>
                <button v-else-if="dataTab === 'input' && row.address === 2" popovertarget="fault-picker" aria-label="故障类型" class="fault-select" :title="faultSummary" @click="openFault">
                  <span>{{ faultSummary }}</span><Icon name="down" :size="14"/>
                </button>
                <input v-else-if="row.field" :value="device[row.field]" :aria-label="row.name" :maxlength="row.count"
                  @input="updateVersion(device,row.field,row.address,row.count,$event.target.value)">
                <select v-else-if="fieldOptions(dataTab,row.address,row.value).length" :aria-label="row.name" v-model.number="selectedRegisters[row.address - 1]">
                  <option v-for="o in fieldOptions(dataTab,row.address,row.value)" :value="o.value" :key="o.value">{{ o.label }}</option>
                </select>
                <input v-else type="number" :aria-label="row.name" v-model.number="selectedRegisters[row.address - 1]"
                  :min="numberRange(dataTab,row.address)[0]" :max="numberRange(dataTab,row.address)[1]">
              </td>
              <td><code :title="row.field ? groupedHex(row) : ''">{{ row.field ? groupedHex(row) : row.value === '' ? '—' : hex(row.value) }}</code></td>
            </tr>
          </tbody>
        </table>
        <div v-if="!filteredRows.length" class="empty">没有匹配的字段<button @click="setTab(dataTab)">清除筛选</button></div>
      </div>
      <footer class="line">
        <span :class="['subdued','line',{fault:dirty}]"><Icon :name="dirty ? 'edit' : canApply ? 'ok' : 'http'" :size="15"/>
          {{ deviceSession?.state === 'RUNNING' ? dirty ? '当前设备有修改待应用' : '已应用 · v' + deviceSession.version : '本地草稿 · 仅预览' }}
        </span>
        <button class="push primary" :disabled="!canApply" :title="canApply ? '更新该网关的全部设备' : '开始模拟后可应用数据'" @click="emit('apply')">
          <Icon name="check"/>应用{{ deviceGateway ? boundName : '' }}数据
        </button>
      </footer>
    </template>
    <div class="empty" v-else>当前网关没有设备，可在上方添加设备或选择已有设备改绑。</div>
  </section>
  <div popover="auto" id="fault-picker" ref="faultMenu" :style="faultStyle">
    <template v-if="device">
      <label v-for="o in faultOptions" :key="o.bit" class="line">
        <input type="checkbox" :checked="isFaultSelected(o.bit)" @change="updateFault(o.bit,$event.target.checked)">{{ o.label }}
      </label>
    </template>
  </div>
</template>
