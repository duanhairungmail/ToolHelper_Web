<script setup>
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { apiValidation } from '@/api/apiValidation'

const props = defineProps({ active: String, connectionId: String, target: String, busy: Boolean })
defineEmits(['login'])
const data = ref(null), draft = ref({}), original = ref({}), editor = ref(null)
const loading = ref(false), writing = ref(false), issue = ref(''), notice = ref('')
const verified = ref(false)
const action = ref(''), selected = ref(''), dirty = ref(false)
let generation = 0, reading
const names = { station: '站点', gateways: '网关', equipment: '设备', io: '输出口', settings: '系统设置' }
const name = computed(() => names[props.active])
const catalog = computed(() => ['station','gateways','equipment'].includes(props.active))
const port = computed(() => data.value?.rows?.find(r => r.id === selected.value))
const blocked = computed(() => props.busy || loading.value || writing.value)
const levels = computed(() => data.value?.alarms ?? [])
const titles = { code: '复位验证码', task: '采集任务周期', alarms: '告警阈值参考设置' }
const editTitle = computed(() => titles[action.value] || (action.value === 'create' ? '新建' : '编辑') + name.value)
function discardDraft() {
  if (writing.value) return false
  if (dirty.value && !window.confirm('放弃尚未提交的修改？')) return false
  dirty.value = false
  return true
}
defineExpose({ discardDraft })
async function reload(clearMessage = true) {
  const round = ++generation
  reading?.abort()
  reading = new AbortController()
  if (clearMessage) notice.value = ''
  issue.value = ''
  data.value = null
  loading.value = !!props.connectionId
  if (!props.connectionId) return
  try {
    const result = await apiValidation.station(props.connectionId, props.active, reading.signal)
    if (round !== generation) return
    data.value = result
    if (props.active === 'io' && !port.value) selected.value = [...result.rows].sort((a,b) => Number(a.ioNum)-Number(b.ioNum))[0]?.id ?? ''
  } catch (e) { if (round === generation) issue.value = e.message }
  finally { if (round === generation) loading.value = false }
}
watch(() => [props.connectionId, props.active], () => {
  dirty.value = false
  editor.value?.close()
  reload()
}, { immediate: true })
onUnmounted(() => { generation++; reading?.abort() })
async function edit(operation, row = {}) {
  if (blocked.value) return
  action.value = operation
  original.value = { ...row }
  draft.value = { ...row }
  if (operation === 'create' && props.active === 'equipment') {
    draft.value = { deviceSpecType:'smoke_a', gateId:data.value.gateways.at(-1)?.id, locId:data.value.stations[0]?.id }
  }
  if (props.active === 'io') draft.value.bound = (row.deviceIds || '').split(',').filter(Boolean)
  if (operation === 'alarms') {
    original.value = Object.fromEntries(levels.value.map(r => [r.id,r.alarmData]))
    draft.value = { ...original.value }
  }
  await nextTick()
  editor.value.showModal()
}
function closeEditor() {
  if (writing.value) return
  editor.value?.close()
  dirty.value = false
  draft.value = {}
}
async function apply(operation, id, values, baseline) {
  if (blocked.value) return
  const labels = { locName:'站点名称', mqttUserName:'MQTT 用户名', password:'MQTT 密码', name:'网关名称',
    deviceName:'设备名称', deviceSpecType:'设备型号', comAddress:'通讯地址', gateId:'所属网关', locId:'安装位置',
    alarmFlag:'报警阈值', deviceIds:'绑定设备', cronExpression:'采集任务周期', resetPwd:'复位验证码' }
  const changes = []
  for (const [key, value] of Object.entries(values)) {
    const label = labels[key] || levels.value.find(r => r.id === key)?.alarmType
    if (!label || String(value ?? '') === String(baseline[key] ?? '')) continue
    changes.push(key === 'password' || key === 'resetPwd' ? label + '：更新' :
      label + '：' + (String(baseline[key] ?? '') || '（空）') + ' → ' + (String(value ?? '') || '（空）'))
  }
  const target = [props.target, name.value, baseline.deviceName || baseline.name || baseline.locName || id].filter(Boolean).join(' · ')
  const prompt = operation === 'delete' ? '确认删除 ' + target + '？' : target + '\n' + changes.join('\n') + '\n确认保存并重新读取？'
  if (!window.confirm(prompt)) return
  const round = generation
  writing.value = true
  verified.value = false
  issue.value = ''
  try {
    const result = await apiValidation.changeStation(props.active, { connectionId:props.connectionId, action:operation,
      id:id || '', values, original:baseline, confirmed:true })
    if (round === generation) { notice.value = result.message; verified.value = result.verified }
  } catch (e) {
    if (round === generation) notice.value = e.message + '。请核对站端当前值；写入请求不会自动重发。'
  } finally {
    writing.value = false
    if (round === generation) { closeEditor(); await reload(false) }
  }
}
function submit() {
  const values = {...draft.value}
  if (props.active === 'io') { values.deviceIds = values.bound.join(','); delete values.bound }
  apply(action.value, action.value === 'code' ? data.value.userId : original.value.id, values, original.value)
}
function remove(row) { apply('delete',row.id,{},row) }
</script>

<template>
  <section class="station">
    <div class="context"><strong>{{ name }}</strong><small>{{ target || '未登录站端' }}</small>
      <button v-if="connectionId" :disabled="blocked" @click="reload()">重新读取</button></div>
    <p v-if="!connectionId">请先使用极早期接口验证的账号连接站端。 <button @click="$emit('login')">登录目标</button></p>
    <p v-if="loading" role="status">正在读取站端配置…</p>
    <p v-if="issue" role="alert">{{ issue }}</p>
    <p v-if="notice" :role="verified?'status':'alert'">{{ notice }}</p>
    <template v-if="data">
      <template v-if="catalog">
        <button v-if="active !== 'station'" class="primary" :disabled="blocked" @click="edit('create')">新建{{ name }}</button>
        <p v-else><small>按当前站点读取和保存。此接口仅返回当前站点。</small></p>
        <div class="records"><table><thead><tr><th>{{ name }}名称</th>
          <template v-if="active==='station'"><th>MQTT 用户名</th><th>MQTT 密码</th></template>
          <template v-else-if="active==='gateways'"><th>订阅主题</th><th>发布主题</th></template>
          <template v-else><th>型号</th><th>通讯地址</th><th>所属网关</th><th>安装位置</th></template><th>操作</th></tr></thead>
          <tbody><tr v-for="r in data.rows" :key="r.id"><td>{{ active==='station' ? r.locName : r.deviceName || r.name }}</td>
            <template v-if="active==='station'"><td>{{ r.mqttUserName }}</td><td>{{ r.passwordSet==='true'?'已设置':'未设置' }}</td></template>
            <template v-else-if="active==='gateways'"><td>{{ r.mqttDownTopic }}</td><td>{{ r.mqttUpTopic }}</td></template>
            <template v-else><td>{{ {smoke_a:'A型',smoke_b:'B型'}[r.deviceSpecType] || r.deviceSpecType }}</td><td>{{ r.comAddress }}</td><td>{{ r.gateName }}</td><td>{{ r.locName }}</td></template>
            <td><div class="row-actions"><button :disabled="blocked || (active==='equipment' && r.deviceType!=='smoke')" @click="edit('save',r)">编辑</button>
              <button v-if="active!=='station'" class="remove" :disabled="blocked || (active==='equipment' && r.deviceType!=='smoke')" @click="remove(r)">删除</button></div></td>
          </tr></tbody></table><p v-if="!data.rows.length">暂无记录</p></div>
      </template>
      <template v-else-if="active==='io'">
        <div class="ports"><button v-for="r in [...data.rows].sort((a,b)=>a.ioNum-b.ioNum)" :key="r.id" :aria-pressed="selected===r.id" @click="selected=r.id">输出口 {{ Number(r.ioNum)+1 }}</button></div>
        <template v-if="port"><p>报警阈值：{{ port.alarmFlag }} 万颗/cc</p>
          <p>关联设备：{{ (port.deviceIds || '').split(',').filter(Boolean).map(id=>data.devices.find(d=>d.id===id)?.deviceName || id).join('、') || '无' }}</p>
          <button :disabled="blocked" @click="edit('save',port)">编辑输出口</button></template>
      </template>
      <template v-else>
        <div class="heading"><span>复位验证码 · {{ data.codeSet?'已设置':'未设置' }}</span><button :disabled="blocked" @click="edit('code')">修改验证码</button></div>
        <div class="heading"><span>采集任务周期 · <code>{{ data.task.cronExpression }}</code></span><button :disabled="blocked" @click="edit('task',data.task)">修改周期</button></div>
        <div class="heading"><h3>告警阈值参考设置</h3><button :disabled="blocked" @click="edit('alarms')">编辑参考值</button></div>
        <div class="fields"><span v-for="l in levels" :key="l.id">{{ l.alarmType }} · {{ l.alarmData }}</span></div>
      </template>
    </template>
    <dialog ref="editor" @cancel.prevent="closeEditor"><form v-if="data" @input="dirty=true" @submit.prevent="submit">
      <fieldset :disabled="writing"><legend>{{ editTitle }}</legend>
        <template v-if="active==='station'">
          <label>站点名称<input v-model.trim="draft.locName" required></label>
          <label>MQTT 用户名<input v-model="draft.mqttUserName" required></label>
          <label>MQTT 密码<input v-model="draft.password" type="password" placeholder="留空保留原值" autocomplete="new-password"></label>
        </template>
        <label v-else-if="active==='gateways'">网关名称<input v-model.trim="draft.name" required></label>
        <template v-else-if="active==='equipment'">
          <label>设备名称<input v-model.trim="draft.deviceName" required></label>
          <label>设备类型<select v-model="draft.deviceSpecType" required><option value="smoke_a">A型</option><option value="smoke_b">B型</option></select></label>
          <label>通讯地址<input v-model.trim="draft.comAddress" required></label>
          <label>所属网关<select v-model="draft.gateId" required><option v-for="g in data.gateways" :key="g.id" :value="g.id">{{ g.name }}</option></select></label>
          <label>安装位置<select v-model="draft.locId" required><option v-for="s in data.stations" :key="s.id" :value="s.id">{{ s.locName }}</option>
            <option v-if="original.locId && !data.stations.some(s=>s.id===original.locId)" :value="original.locId">{{ original.locName }}</option></select></label>
        </template>
        <template v-else-if="active==='io'"><div>极早期选型（可多选）</div>
          <label v-for="d in data.devices" :key="d.id" class="check"><input v-model="draft.bound" type="checkbox" :value="d.id">{{ d.deviceName }}</label>
          <label>报警阈值（万颗/cc）<input v-model="draft.alarmFlag" type="number" min="0" max="9999" required></label></template>
        <template v-else>
          <label v-if="action==='code'">新复位验证码<input v-model="draft.resetPwd" type="password" required autocomplete="new-password"></label>
          <label v-if="action==='task'">采集任务周期（Quartz Cron）<input v-model.trim="draft.cronExpression" required></label>
          <template v-if="action==='alarms'"><label v-for="l in levels" :key="l.id">{{ l.alarmType }}<input v-model="draft[l.id]" type="number" min="0" required></label></template>
          <label v-if="action!=='task'">当前用户登录密码<input v-model="draft.confirmPassword" type="password" required autocomplete="current-password"></label>
        </template>
        <div class="buttons"><button type="button" @click="closeEditor">取消</button><button class="primary" :disabled="blocked">{{ writing?'正在提交…':'保存并回读' }}</button></div>
      </fieldset>
    </form></dialog>
  </section>
</template>
<style scoped>
.station { padding:18px; min-width:0; }
.context,.heading,.buttons,.ports {display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.context,.heading {justify-content:space-between;margin-bottom:14px}
small,summary,.records p {color:var(--sub)}
.ports {margin-bottom:18px}
button,input,select {font:inherit;color:inherit;border:1px solid var(--line);border-radius:6px;padding:7px 11px;background:white}
button,summary {cursor:pointer}
button[aria-pressed=true] {color:var(--brand);background:#edf3ff;border-color:#c1d3ff}
button.primary {background:var(--brand);color:white;border-color:var(--brand)}
.fields {display:grid;grid-template-columns:repeat(auto-fit,minmax(min(190px,100%),1fr));gap:14px}
label {display:grid;gap:5px}
fieldset,h3 {grid-column:1/-1;margin:0}
fieldset {min-width:0;border:1px solid var(--line);border-radius:6px;padding:10px}
.check {display:inline-flex;align-items:center;margin:4px 12px 4px 0}
input,select {width:100%;box-sizing:border-box;min-width:0}
.check input {width:auto}
.buttons {justify-content:flex-end;margin-top:16px}
.row-actions {display:flex;gap:6px;white-space:nowrap}
.remove {color:var(--fail)}
.records {overflow:auto}
table {width:100%;border-collapse:collapse}
th,td {padding:8px;text-align:left;border-bottom:1px solid var(--line)}
dialog {width:min(420px,92vw);box-sizing:border-box;border:1px solid var(--line);border-radius:10px;padding:20px;color:var(--ink)}
dialog::backdrop {background:#18284266}
dialog label {margin-top:12px}
[role=status] {color:var(--ok)}
[role=alert] {color:var(--fail)}
details {border-top:1px solid var(--line);margin-top:14px;padding-top:10px}
</style>
