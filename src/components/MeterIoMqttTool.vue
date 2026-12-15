<script setup>
import { computed } from 'vue'
import { meterRegisters } from '../utils/simulatedMeter.js'
import { bitmask, hexByte } from '../composables/useMeterIoWorkbench.js'
import Icon from './ApiValidationIcon.vue'

const props = defineProps({ lab: Object, runtime: Object, routeName: String })
defineEmits(['bind', 'apply'])
const { lab, runtime } = props
const { ioExternalUpdate, busy, ready, ioSupported, meterSupported } = runtime
const { tab, selectedMeter, activeMeter: meter, io, boundGateway, boundSession, dirty, locked,
  validationError, commandChannel, commandValue, ioPreviewMode } = lab
const registers = computed(() => validationError.value || tab.value !== 'meter'
  ? [] : meterRegisters(selectedMeter.value, meter.value))
function fieldHex(field) {
  const start = Number(field.address)
  const width = ['voltage', 'frequency', 'powerFactor'].includes(field.key) ? 1 : 2
  return registers.value.slice(start, start + width).map(v => v.toString(16).padStart(4, '0').toUpperCase()).join(' ') || '—'
}
const channels = [
  { key: 'inputs', name: '输入信号', prefix: 'IN', on: '有效', off: '无效', fc: 'FC 02' },
  { key: 'outputs', name: '继电器输出', prefix: 'OUT', on: '闭合', off: '断开', fc: 'FC 01' }
]
// 单路操作同时更新控制预览；批量操作不改变另一组触点。
function toggle(key, i) {
  if (key === 'inputs') {
    io.value.inputs[i] = !io.value.inputs[i]
    ioPreviewMode.value = 'inputs'
  } else {
    commandChannel.value = String(i)
    commandValue.value = io.value.outputs[i] ? 'off' : 'on'
    lab.control()
  }
}
function setAll(key, value) {
  if (key === 'inputs') {
    lab.allInputs(value)
    ioPreviewMode.value = 'inputs'
  } else {
    io.value.outputs.fill(value)
    ioPreviewMode.value = value ? 'allOn' : 'allOff'
  }
}
const conflict = computed(() => tab.value === 'io' && ioExternalUpdate.value)
const canApply = computed(() => ready.value && !busy.value && !conflict.value && !validationError.value
  && boundSession.value?.state === 'RUNNING' && (tab.value === 'io' ? ioSupported.value : meterSupported.value))
</script>

<template>
  <section class="sheet results lab-editor">
    <header class="line editor-head">
      <h2><Icon :name="tab === 'io' ? 'network' : 'list'" :size="18"/>{{ tab === 'io' ? 'I/O 通道状态' : '电表数据编辑' }}</h2>
      <span class="subdued">{{ tab === 'io' ? io.model : meter.model }} · 地址 {{ tab === 'io' ? '254 / FE' : meter.address }}</span>
      <button class="push" :disabled="locked" @click="$emit('bind')"><Icon name="link"/>{{ boundGateway ? '绑定网关 · ' + routeName : '绑定网关' }}<Icon name="down" :size="13"/></button>
    </header>
    <template v-if="tab === 'meter'">
      <div class="reading-strip">
        <div v-for="key in ['voltage','current','power','totalEnergy']" :key="key">
          <template v-for="f in meter.fields.filter(item => item.key === key)" :key="f.key">
            <span>{{ f.label }}</span>
            <div><b :title="f.value">{{ f.value === '' ? '—' : f.value }}</b> {{ f.unit }}</div>
          </template>
        </div>
      </div>
      <div class="measurement-list">
        <table class="data meter-table">
          <thead><tr><th>协议地址</th><th>测量项目</th><th>模拟值</th><th>HEX</th></tr></thead>
          <tbody>
            <tr v-for="field in meter.fields" :key="meter.id + field.key">
              <td><code>{{ field.address }}</code></td><td>{{ field.label }}</td>
              <td><label class="measure-value"><input type="number" :step="field.step" :value="field.value"
                :aria-label="meter.model + ' ' + field.label" @input="field.value = $event.target.value"><span>{{ field.unit }}</span></label></td>
              <td><code>{{ fieldHex(field) }}</code></td>
            </tr>
            <tr v-if="selectedMeter === 'dc'">
              <td><code>0x0010</code></td><td>波特率原始字</td>
              <td><input aria-label="波特率原始字" type="number" min="0" max="65535" :value="meter.baudRateRaw" @input="meter.baudRateRaw = $event.target.value"></td>
              <td><code>{{ fieldHex({address:16}) }}</code></td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="lab-note line"><Icon name="http"/>{{ boundGateway && lab.deviceCount(boundGateway.key) === 2 ? '两块电表共用' + routeName + '，应用时会一起更新。' : '直流电表地址固定为 1，交流电表地址固定为 2。' }}</div>
    </template>
    <div v-else class="channels">
      <div v-for="group in channels" :key="group.key" class="channel-group" :class="group.key">
        <div class="line channel-head">
          <h2>{{ group.name }}</h2><code>{{ group.fc }}</code>
          <button class="text push" @click="setAll(group.key,true)">全部{{ group.on }}</button>
          <button class="text" @click="setAll(group.key,false)">全部{{ group.off }}</button>
        </div>
        <div class="ports">
          <button v-for="(on,i) in io[group.key]" :key="i" role="switch" :aria-checked="on"
            :aria-label="group.prefix + (i+1)" @click="toggle(group.key,i)">
            <strong>{{ group.prefix }}{{ i+1 }}</strong>
            <svg v-if="group.key==='outputs'" width="50" height="26" viewBox="0 0 50 26" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round">
              <path d="M2 19H10M40 19H48"/><circle cx="13" cy="19" r="3"/><circle cx="37" cy="19" r="3"/>
              <path :d="on ? 'M16 19H34' : 'M15 17L33 6'"/>
            </svg>
            <span v-else class="input-toggle"></span>
            <small>{{ on ? group.on : group.off }}</small>
          </button>
        </div>
        <div class="line mask"><span>{{ group.prefix }} 位图</span><code>{{ [...io[group.key]].reverse().map(Number).join(' ') }}</code>
          <b>0x{{ hexByte(bitmask(io[group.key])) }}</b>
        </div>
      </div>
      <div class="line control-line">
        <b>单路控制</b>
        <select v-model="commandChannel" aria-label="控制通道"><option v-for="n in 4" :key="n" :value="String(n-1)">OUT{{ n }}</option></select>
        <select v-model="commandValue" aria-label="控制动作"><option value="on">闭合</option><option value="off">断开</option></select>
        <button @click="lab.control">修改草稿</button>
      </div>
      <div class="lab-note line"><Icon name="http"/>监测软件回读的是 OUT 输出状态，修改 IN 不会联动 OUT。</div>
    </div>
    <div role="alert" class="lab-note fail" v-if="validationError">{{ validationError }}</div>
    <div role="alert" class="lab-note fail" v-if="conflict">运行值已被外部更新，请先加载运行值，再重新编辑。</div>
    <footer class="line">
      <span class="subdued line" :class="{fault:dirty}"><Icon :name="dirty ? 'edit' : 'http'"/>
        {{ boundSession?.state === 'RUNNING' ? dirty ? '有修改待应用' : '已应用 · v' + boundSession.version : '本地草稿 · 仅预览' }}
      </span>
      <button class="text" v-if="tab==='io' && boundSession" :disabled="busy || !ready" @click="runtime.loadIoRunning()">加载运行值</button>
      <button class="primary push" :disabled="!canApply" @click="$emit('apply')"><Icon name="check"/>应用{{ boundGateway ? routeName : '' }}数据</button>
    </footer>
  </section>
</template>
