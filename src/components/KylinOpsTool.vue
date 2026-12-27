<script setup>
import { computed, nextTick, ref, watch, watchEffect } from 'vue'
import Icon from './KylinIcon.vue'
import KylinActivationDialog from './KylinActivationDialog.vue'
import { useAppStore } from '../stores/app.js'
import { createKylinParams, useKylinOps, kylinLabel as label } from '../composables/useKylinOps.js'
const { caps, connection, key, feature, action, host, port, username, password, sudoPassword, vncPassword, params,
  scan, checks, plan, task, backups, error, notice, running, busy, pending, currentFeature, refresh, probe, trust,
  connect, disconnect, inspect, beginAction, approve, closePlan, cancel, sudoRemembered, clearSudo,
  activationTask, activationDialog, activationQrUrl, activationForm, activationRecord, activationRunning, activationUncertain, activationDraft, codeSubmitted,
  openActivation, openActivationExport, closeActivation, startActivation, submitActivationCode, cancelActivation, exportActivation } = useKylinOps()
const store = useAppStore()
feature.value = 'logs'
const tab = ref('backups')
const filter = ref('all')
const locked = computed(() => busy.value || !!plan.value || !!activationDialog.value)
const policyFields = {
  logs: [
    { key: 'journalDays', name: 'Journal 保留天数', min: 7, max: 3650 },
    { key: 'fileDays', name: '文件保留天数', min: 30, max: 3650 },
    { key: 'schedule', name: '清理计划' }
  ],
  reboot: [
    { key: 'desktopUser', name: '桌面登录用户', maxlength: 32 },
    { key: 'schedule', name: '执行计划（目标时区）' }
  ],
  vnc: [
    { key: 'listenAddress', name: '监听 IPv4' },
    { key: 'port', name: 'VNC 端口', min: 1024, max: 65535 }
  ],
  opengauss: [
    { key: 'listenAddress', name: '监听 IPv4' },
    { key: 'allowedCidr', name: '授权来源 CIDR', placeholder: '192.168.31.0/24' }
  ]
}
const fields = computed(() => policyFields[feature.value] || [])
const defaults = computed(() => createKylinParams(feature.value))
const dirty = computed(() => fields.value.some(({ key }) => params.value[key] !== defaults.value[key]))
function resetFields() {
  for (const { key } of fields.value) params.value[key] = defaults.value[key]
}

const confirmationDialog = ref(null), connectionDialog = ref(null), connectionOpen = ref(false), showKey = ref(false)
const featurePresentation = {
  activation: { icon: 'key', name: '系统激活', sub: '授权状态与密钥激活' },
  reboot: { icon: 'clock', name: '定时重启', sub: '计划任务与自动登录' },
  logs: { icon: 'file', name: '日志优化', sub: '保留规则与定时清理' },
  vnc: { icon: 'monitor', name: 'VNC Server', sub: '远程桌面服务' },
  opengauss: { icon: 'database', name: 'openGauss 配置', sub: '访问控制与配置替换' },
  patch: { icon: 'shield', name: '漏洞检测', sub: '补丁扫描、修复与验证' },
  optimization: { icon: 'sliders', name: '系统优化', sub: '按需选择系统策略' }
}
const presentation = computed(() => featurePresentation[feature.value] || { icon: 'sliders', name: currentFeature.value?.name, sub: '' })
const selectedBackups = computed(() => backups.value.filter(item => item.feature === feature.value))
const activationFinding = computed(() => checks.value.activation?.findings?.find(item => item.id === 'activation'))
const activationStatus = computed(() => activationFinding.value?.status)
const activationSummary = computed(() => ({ ACTIVATED: '系统已激活', NOT_ACTIVATED: '系统尚未激活', UNKNOWN: '激活状态无法判断' })[activationStatus.value] || '等待激活检测')
const currentTask = computed(() => activationRunning.value || (feature.value === 'activation' && activationTask.value) ? activationTask.value : task.value || activationTask.value)
const targetText = computed(() => connection.value ? `${connection.value.username}@${connection.value.host}:${connection.value.port}` : '尚未连接主机')
const fingerprint = computed(() => connection.value?.fingerprint || key.value?.fingerprint)
const activity = ref([])
const timeText = value => value ? new Date(value).toLocaleTimeString('zh-CN', { hour12: false }) : '尚未检查'
const tone = value => {
  if (['ACTIVATED', 'SUCCEEDED', 'COMPLIANT', 'PATCH_VERIFIED', 'PATCH_VERSION_REACHED', 'PRESENT'].includes(value)) return 'green'
  if (['FAILED', 'PACKAGE_UNHEALTHY', 'PATCH_NOT_VERIFIED'].includes(value)) return 'red'
  if (['NOT_ACTIVATED', 'PATCH_REQUIRED', 'NOT_COMPLIANT', 'UNKNOWN', 'PARTIAL', 'UNKNOWN_REMOTE_STATE'].includes(value)) return 'amber'
  if (['RUNNING', 'QUEUED', 'CANCELLING', 'WAITING_CODE'].includes(value)) return 'indigo'
  return 'neutral'
}
// 记录仅含操作名称、状态与时间；不复制响应详情、指纹或任何凭据到会话记录中。
function record(title, detail, icon = 'check') {
  activity.value = [{ title, detail, icon, time: timeText(new Date()) }, ...activity.value].slice(0, 20)
}
function closeConnection() { connectionOpen.value = false; password.value = '' }
async function connectFromDialog() {
  await connect()
  if (!error.value && connection.value?.connected) closeConnection()
}
const actionText = (value, featureId = feature.value) => ({ DEPLOY: '部署', UNINSTALL: featureId === 'optimization' ? '恢复优化' : '卸载',
  START: '启动', STOP: '停止', CLEAN_NOW: '立即清理', RELOAD: '重新加载配置', APPLY: '优化选中', REPAIR: '修复' }[value] || label(value))
const directActions = computed(() => (currentFeature.value?.actions || []).filter(item => item !== 'RESTORE'))
const hasBackup = computed(() => selectedBackups.value.length > 0)
watch(connectionOpen, async value => { await nextTick(); if (value && !connectionDialog.value?.open) connectionDialog.value?.showModal() })
watch(() => connection.value?.connectionId, (value, previous) => {
  showKey.value = false
  if (value !== previous) {
    activity.value = []
    filter.value = 'all'
    tab.value = 'backups'
  }
  if (value) record('SSH 连接已建立', '主机身份已核对，可按需检查与操作', 'link')
})
watch(() => Object.values(checks.value), (results, previous) => {
  const value = results.find(item => !previous.includes(item))
  if (!value || !connection.value || value.feature !== feature.value) return
  filter.value = 'all'
  tab.value = 'results'
  record(`${featurePresentation[value.feature]?.name || '策略'} · 检查完成`, `${value.findings?.length || 0} 项检查结果已更新`, 'scan')
})
watch(() => [task.value?.taskId, task.value?.status], ([id, status], previous) => {
  if (id && id !== previous?.[0]) {
    filter.value = 'all'
    tab.value = 'activity'
  }
  if (id && (!previous || previous[0] !== id || previous[1] !== status)) record(`${featurePresentation[task.value.feature]?.name || '策略'} · ${actionText(task.value.action, task.value.feature)}`, label(status), 'history')
})
watch(() => [activationTask.value?.taskId, activationTask.value?.status], ([id, status], previous) => {
  if (id && (!previous || previous[0] !== id || previous[1] !== status)) record('密钥激活', label(status), 'key')
})
watch(activationRecord, () => { showKey.value = false })
watch(plan, async value => {
  await nextTick()
  if (value && plan.value === value && !confirmationDialog.value?.open) confirmationDialog.value?.showModal()
})
watchEffect(() => {
  if (error.value) store.setStatus(`KylinOS：${error.value.message}`, 'error')
  else if (activationUncertain.value) store.setStatus('KylinOS：激活请求结果待确认，请刷新状态')
  else if (running.value) { const current = activationRunning.value ? activationTask.value : task.value; store.setStatus(`KylinOS：${label(current?.status)} · ${label(current?.step)}`) }
  else if (connection.value?.connected) store.setStatus(`KylinOS：SSH已连接 ${connection.value.host}`, 'success')
  else store.setStatus('KylinOS：SSH未连接')
})

// 已观察到文件或服务不等于配置合规，只有明确的问题才标记为需复核。
const stateLabels = { all: '全部状态', checked: '已检查', review: '需复核', idle: '未检查' }
function checkState(id) {
  const result = checks.value[id]
  if (!result) return 'idle'
  const review = ['FAILED', 'PACKAGE_UNHEALTHY', 'PATCH_NOT_VERIFIED', 'NOT_ACTIVATED', 'PATCH_REQUIRED',
    'NOT_COMPLIANT', 'UNKNOWN', 'PARTIAL', 'UNKNOWN_REMOTE_STATE']
  return result.findings.some(item => review.includes(item.status)) ? 'review' : 'checked'
}
const visibleFeatures = computed(() => (caps.value?.features || []).filter(item =>
  filter.value === 'all' || checkState(item.id) === filter.value
))
watch(filter, () => {
  if (visibleFeatures.value.length && !visibleFeatures.value.some(item => item.id === feature.value)) {
    feature.value = visibleFeatures.value[0].id
  }
})
watch(feature, () => {
  tab.value = scan.value ? 'results' : 'backups'
  showKey.value = false
})
watch(activationRunning, active => {
  if (active) {
    filter.value = 'all'
    feature.value = 'activation'
  }
})
</script>

<template>
  <div class="ops kylin-workbench">
    <header class="ops-heading">
      <h1>KylinOS 运维策略</h1>
      <span class="ops-connection" :class="{ online: connection?.connected }">
        <i></i>{{ connection?.connected ? 'SSH 已连接' : '未连接' }}
        <code v-if="connection">{{ targetText }}</code>
      </span>
      <div class="ops-actions">
        <button class="icon-button" aria-label="刷新状态" title="刷新状态" :disabled="pending" @click="refresh"><Icon name="refresh" :size="17" /></button>
        <button class="button" :class="{ primary: !connection }" :disabled="locked" @click="connectionOpen = true"><Icon name="link" :size="16" />连接管理</button>
      </div>
    </header>
    <div v-if="error" class="feedback error" role="alert"><Icon name="warning" :size="18" /><div>{{ error.message }}<small>{{ error.code }}<template v-if="error.requestId"> · {{ error.requestId }}</template></small></div><button class="button compact" @click="refresh">刷新状态</button></div>
    <p v-if="notice" class="feedback notice" role="status"><Icon name="info" :size="17" />{{ notice }}</p>
    <div class="ops-grid">
      <aside class="ops-sheet ops-rail" aria-label="运维策略">
        <header>
          <h3>运维策略</h3>
          <select v-model="filter" aria-label="筛选策略" :disabled="locked || !caps">
            <option v-for="(name, id) in stateLabels" :key="id" :value="id">{{ name }}</option>
          </select>
        </header>
        <template v-if="visibleFeatures.length">
          <div class="ops-menu">
            <button v-for="item in visibleFeatures" :key="item.id" class="ops-choice" :disabled="locked" :aria-pressed="feature === item.id" @click="feature = item.id">
              <span class="ops-tile"><Icon :name="featurePresentation[item.id]?.icon || 'sliders'" :size="18" /></span>
              <b>{{ featurePresentation[item.id]?.name || item.name }}</b>
              <span class="ops-status" :class="checkState(item.id)">{{ stateLabels[checkState(item.id)] }}</span>
            </button>
          </div>
          <div class="ops-mobile">
            <select v-model="feature" aria-label="切换运维策略" :disabled="locked">
              <option v-for="item in visibleFeatures" :key="item.id" :value="item.id">
                {{ featurePresentation[item.id]?.name || item.name }} · {{ stateLabels[checkState(item.id)] }}
              </option>
            </select>
          </div>
        </template>
        <p v-else class="ops-empty">{{ caps ? '暂无匹配项' : error ? '功能读取失败' : '正在读取功能…' }}</p>
      </aside>

      <div class="ops-stack">
        <section v-if="caps && !visibleFeatures.length" class="ops-sheet ops-empty">没有符合条件的策略，请切换筛选条件。</section>
        <section v-else class="ops-sheet editor">
          <header class="ops-head">
            <div>
              <h2>{{ presentation.name }}</h2>
              <small>{{ currentFeature?.description || presentation.sub }}</small>
            </div>
            <button class="button" :disabled="locked || !connection || !currentFeature" @click="inspect">
              <Icon :name="pending ? 'refresh' : 'scan'" :size="17" :class="{ spinning: pending }" />
              {{ pending ? '处理中…' : feature === 'activation' ? '激活检测' : '检查策略' }}
            </button>
          </header>
          <div class="check-note" :class="checkState(feature)" role="status">
            <Icon name="info" :size="17" />
            <span v-if="!connection">请在连接管理中核对主机指纹并连接 SSH。</span>
            <span v-else-if="feature === 'activation'">{{ activationSummary }} · {{ activationFinding?.detail || '检查后可读取服务序列号' }}</span>
            <span v-else-if="scan">{{ stateLabels[checkState(feature)] }} · {{ scan.findings.length }} 条检查结果</span>
            <span v-else>尚未检查此策略，点击“检查策略”读取主机状态。</span>
            <small v-if="scan">检查于 {{ timeText(scan.checkedAt) }}</small>
          </div>
          <div v-if="fields.length" class="parameter-area">
            <div class="param-row captions"><span>参数名称</span><span>默认值</span><span>拟修改值</span></div>
            <label v-for="field in fields" :key="field.key" class="param-row">
              <span>{{ field.name }}</span>
              <code>{{ defaults[field.key] || '—' }}</code>
              <input v-model="params[field.key]" :type="field.min ? 'number' : 'text'" :aria-label="field.name"
                :min="field.min" :max="field.max" :placeholder="field.placeholder" :maxlength="field.maxlength"
                :disabled="locked" :class="{ changed: params[field.key] !== defaults[field.key] }" />
            </label>
            <div class="inline-note"><Icon name="info" :size="16" />
              <span v-if="feature === 'reboot'">按目标时区执行，计划使用五段数字或 *。部署不立即重启。计划触发时临时启用 LightDM 自动登录，启动后最多等待指定用户 X11 会话 60 秒再移除配置，清理失败需现场核对。</span>
              <span v-else-if="feature === 'logs'">按保留规则清理归档与临时文件。立即清理前请预览范围，已删除的内容不可恢复。</span>
              <span v-else-if="feature === 'vnc'">默认使用回环地址，局域网监听需明确填写。VNC 口令在部署确认时填写。</span>
              <span v-else>仅修改授权来源时可重新加载配置。修改监听 IPv4 后，需在部署完成后重启数据库服务，现有连接将断开。</span>
            </div>
          </div>
          <div v-else-if="feature === 'patch'" class="parameter-area"><div class="patch-package"><div class="file-icon"><Icon name="file" :size="24" /></div><div><strong>{{ caps?.patch?.file || '补丁资源尚未获取' }}</strong><p>目标版本 {{ caps?.patch?.version || '—' }} · {{ caps?.patch?.architecture || '—' }}</p></div><span class="badge neutral">本地补丁</span></div><div class="inline-note"><Icon name="info" :size="16" />修复会上传并安装提供的补丁，安装脚本会启用并重启离线升级服务；验证包版本、配置和服务状态。结果仅基于此补丁版本，不代表其他漏洞均已修复。</div></div>
          <div v-else-if="feature === 'optimization'" class="optimization-list"><div class="list-heading"><h3>选择优化项</h3><span>已选 {{ params.optimizationIds.length }} 项</span></div><label v-for="item in caps?.optimizations || []" :key="item.id" class="optimization-row"><input v-model="params.optimizationIds" type="checkbox" :value="item.id" :disabled="busy || item.readOnly" :aria-label="`选择 ${item.name}`" /><span><strong>{{ item.name }}</strong><small>{{ item.impact }}</small></span><span class="badge neutral"><Icon v-if="item.readOnly" name="lock" :size="11" />{{ item.readOnly ? '只读检查' : '可预览应用' }}</span></label></div>

          <div v-if="connection && connection.system.uid !== '0'" class="sudo-inline"><Icon name="lock" :size="18" /><template v-if="sudoRemembered"><span role="status">sudo 密码已临时记住，本次连接内自动复用。</span><button class="text-action" :disabled="busy || !!plan" @click="clearSudo">清除凭据</button></template><template v-else><label>sudo 密码（{{ connection.username }}）<input v-model="sudoPassword" type="password" maxlength="2048" autocomplete="new-password" :disabled="busy || !!plan" placeholder="通常为当前 SSH 用户的密码" /></label><small>免密 sudo 可留空；验证成功后临时复用</small></template></div>
          <div class="action-bar">
            <div class="primary-actions">
              <button v-if="feature === 'activation'" class="button primary" :disabled="locked || !connection || activationStatus === 'ACTIVATED'" @click="openActivation"><Icon name="key" :size="16" />密钥激活</button>
              <button v-for="item in directActions" :key="item" class="button"
                :class="{ primary: ['DEPLOY','REPAIR','APPLY'].includes(item), 'danger-text': ['UNINSTALL','STOP','CLEAN_NOW','RESTART'].includes(item) }"
                :disabled="locked || !connection || (item === 'UNINSTALL' && !hasBackup) || (item === 'APPLY' && !params.optimizationIds.length)"
                :title="item === 'UNINSTALL' ? '恢复到本工具首次变更前，保留原有配置' : undefined" @click="beginAction(item)">
                {{ item === 'DEPLOY' ? '预览部署' : actionText(item) }}
              </button>
            </div>
            <button v-if="dirty" class="button ghost" :disabled="locked" @click="resetFields"><Icon name="refresh" :size="14" />还原输入</button>
            <button v-if="feature === 'activation'" class="button ghost" :disabled="busy || !connection || !scan" @click="openActivationExport"><Icon name="download" :size="17" />导出激活信息</button>
          </div>
          <div class="action-hint"><Icon name="info" :size="13" /><span>{{ feature === 'activation' ? '微信扫码获取激活码后，在本工具中提交；已激活系统不可再次激活。' : '部署或修复前预览影响；卸载恢复到本工具首次变更前，保留原有配置。' }}</span></div>
        </section>

        <section v-if="running || task || activationTask" class="task-card" aria-label="执行任务"><div class="task-heading"><span :class="{ spinning: running }"><Icon :name="running ? 'refresh' : 'history'" :size="18" /></span><h3>{{ activationUncertain ? '激活请求结果待确认' : `${label(currentTask?.status)} · ${label(currentTask?.step)}` }}</h3><span v-if="currentTask" class="badge" :class="tone(currentTask.status)">{{ label(currentTask.status) }}</span></div><p>{{ activationUncertain ? '请刷新状态查询原任务，不要重复启动。' : currentTask?.message }}</p><div v-if="running" class="task-track" aria-hidden="true"><i></i></div><div class="task-actions"><button v-if="activationRunning && !activationDialog" class="button compact" @click="activationDialog = 'activate'">查看激活任务</button><button v-if="activationUncertain" class="button compact" @click="refresh">刷新状态</button><button v-if="running && currentTask && !activationUncertain" class="button compact danger-text" :disabled="pending || currentTask.status === 'CANCELLING'" @click="cancel">停止后续步骤</button><details v-if="currentTask"><summary>任务详情</summary><p class="wrap">任务 {{ currentTask.taskId }}<template v-if="currentTask.backupId"> · {{ currentTask.feature === 'patch' ? '安装记录' : '备份' }} {{ currentTask.backupId }}</template><template v-if="currentTask.code"> · {{ currentTask.code }}</template></p><p>停止不保证撤销已发出的写操作。断线、超时或部分生效需重新扫描核对；软件包升级不提供一键回滚。</p></details></div></section>
        <section v-if="visibleFeatures.length" class="ops-sheet records">
          <div class="ops-tabs">
            <button :aria-pressed="tab === 'backups'" @click="tab = 'backups'"><Icon name="history" :size="16" />变更与备份</button>
            <button :aria-pressed="tab === 'results'" @click="tab = 'results'"><Icon name="scan" :size="16" />检查结果</button>
            <button :aria-pressed="tab === 'activity'" @click="tab = 'activity'"><Icon name="clock" :size="16" />操作记录</button>
          </div>
          <template v-if="tab === 'backups'">
            <div v-if="hasBackup" class="backup-list">
              <p>卸载会恢复首次变更前的配置，也可选择指定的历史备份。</p>
              <div class="backup-actions"><select v-model="params.backupId" aria-label="本功能历史备份" :disabled="busy"><option value="">请选择备份</option><option v-for="item in selectedBackups" :key="item.backupId" :value="item.backupId">{{ new Date(item.createdAt).toLocaleString() }} · {{ item.backupId }}</option></select><button class="button compact" :disabled="busy || !connection || !selectedBackups.some(item => item.backupId === params.backupId)" @click="beginAction('RESTORE')">恢复该备份</button></div>
            </div>
            <p v-else class="ops-empty">{{ connection ? '此策略暂无可恢复的备份' : '连接主机后可查看此策略的历史备份' }}</p>
          </template>
          <div v-else-if="tab === 'results'" class="results-card">
          <div v-if="scan" class="table-scroll"><table><thead><tr><th>检查对象</th><th>结果</th><th>说明</th><template v-if="scan.feature === 'activation'"><th>服务序列号</th><th>激活密钥</th><th>主机 SN 码</th></template></tr></thead><tbody><tr v-for="item in scan.findings" :key="item.id"><td><span class="object-cell"><Icon v-if="item.id === 'activation'" name="monitor" :size="16" />{{ item.id === 'activation' ? '系统激活' : item.id }}</span></td><td><span class="badge" :class="tone(item.status)">{{ label(item.status) }}</span></td><td class="cell-note wrap">{{ item.detail }}<template v-if="scan.feature === 'activation' && !scan.activation?.serialNumber"><br>服务序列号{{ ({ MISSING: '文件不存在', UNREADABLE: '读取失败', INVALID: '字段格式无效' })[scan.activation?.serialStatus] || '未获取' }}</template></td><template v-if="scan.feature === 'activation'"><td class="mono wrap">{{ scan.activation?.serialNumber || '未获取' }}</td><td><div class="key-cell"><span class="wrap">{{ activationRecord?.activationKey ? showKey ? activationRecord.activationKey : '••••••••' : '无' }}</span><button v-if="activationRecord?.activationKey" class="icon-button tiny" :aria-label="showKey ? '隐藏激活密钥' : '显示激活密钥'" @click="showKey = !showKey"><Icon name="eye" :size="15" /></button></div></td><td class="cell-note">由目标系统自动绑定</td></template></tr></tbody></table></div>
            <p v-else class="ops-empty">尚无检查结果</p>
            <div class="verify" v-if="connection">
              <button class="button" :disabled="locked" @click="inspect"><Icon name="circleCheck" :size="16" />验证</button>
            </div>
          </div>
                  <section v-else class="activity-card"><header><h3><Icon name="history" :size="16" />操作记录</h3><span>当前会话</span></header><div v-for="(item, index) in activity" :key="index" class="activity-item"><time>{{ item.time }}</time><span class="activity-dot"><Icon :name="item.icon" :size="12" /></span><div><strong>{{ item.title }}</strong><p>{{ item.detail }}</p></div></div><p v-if="!activity.length" class="activity-empty">本次会话暂无操作记录。</p></section>
        </section>
      </div>
    </div>

    <dialog v-if="connectionOpen" ref="connectionDialog" class="workbench-dialog" aria-labelledby="connection-title" @cancel.prevent="!busy && closeConnection()">
      <header class="dialog-header"><div><div class="section-eyebrow">TOOLHELPER / CONNECTION</div><h2 id="connection-title">连接管理</h2></div><button class="icon-button" aria-label="关闭连接管理" :disabled="busy" @click="closeConnection"><Icon name="close" /></button></header>
      <p class="dialog-subtitle">先核对主机身份，再通过 SSH 认证。连接不会自动部署或重启。</p>
      <form @submit.prevent="connectFromDialog"><div v-if="!connection" class="form-grid"><label>主机 IP 或 DNS<input v-model="host" :disabled="busy" maxlength="253" required /></label><label>SSH 端口<input v-model.number="port" type="number" min="1" max="65535" :disabled="busy" required /></label><label>SSH 用户名<input v-model="username" :disabled="busy" maxlength="64" autocomplete="off" required /></label><label>SSH 密码<input v-model="password" type="password" :disabled="busy" maxlength="2048" autocomplete="new-password" required /></label></div>
        <div v-if="connection" class="connection-info"><strong>{{ targetText }}</strong><p>{{ connection.system.os }} {{ connection.system.version }} · {{ connection.system.arch }} · {{ connection.system.display }} · {{ connection.system.timezone }} · UID {{ connection.system.uid }}</p></div>
        <div class="fingerprint-box"><Icon name="fingerprint" :size="23" /><div><strong>{{ connection || key?.trusted ? '主机指纹已信任' : key ? '已探测，请通过可信渠道核对' : '请先探测主机指纹' }}</strong><p class="wrap mono">{{ fingerprint || '尚未获取指纹' }}</p><small v-if="key && !connection">{{ key.algorithm }} · {{ key.host }}:{{ key.port }}</small></div></div>
        <div v-if="!connection" class="button-row"><button type="button" class="button" :disabled="busy || !caps" @click="probe">探测主机指纹</button><button type="button" class="button" :disabled="busy || !key || key.trusted" @click="trust">核对并信任指纹</button></div>
        <div v-if="connection && connection.system.uid !== '0'" class="sudo-status"><Icon name="lock" :size="17" /><span>{{ sudoRemembered ? 'sudo 密码已临时记住' : 'sudo 待验证' }}</span><button type="button" class="text-action" :disabled="busy" @click="clearSudo">清除凭据</button></div>
        <p class="inline-note"><Icon name="info" :size="16" />SSH 密码提交或关闭窗口后清空。连接空闲 15 分钟断开；sudo 密码仅在页面及当前连接中临时记住，超时、认证失败或离开页面后清除。</p>
        <p v-if="error" class="feedback error wrap" role="alert">{{ error.message }}<br>{{ error.code }}<template v-if="error.requestId"> · {{ error.requestId }}</template></p>
        <footer class="dialog-footer"><span>指纹变化会拒绝连接</span><button v-if="connection" type="button" class="button danger-text" :disabled="busy" @click="disconnect">断开连接</button><button v-else class="button primary" :disabled="busy || !key?.trusted || !password">{{ pending ? '连接处理中…' : '连接 SSH' }}</button></footer>
      </form>
    </dialog>

    <KylinActivationDialog v-if="activationDialog" :mode="activationDialog" :form="activationForm" :task="activationDialog === 'activate' && !activationDraft ? activationTask : null" :qr-url="activationQrUrl" :running="activationRunning" :pending="pending" :uncertain="activationUncertain" :submitted="codeSubmitted" :target="targetText" :error="error" @close="closeActivation" @start="startActivation" @submit="submitActivationCode" @cancel="cancelActivation" @export="exportActivation" @refresh="refresh" />

    <dialog v-if="plan" ref="confirmationDialog" class="workbench-dialog wide-dialog" aria-labelledby="kylin-confirm-title" @cancel.prevent="closePlan">
      <header class="dialog-header"><div><div class="section-eyebrow">TOOLHELPER / CONFIRM</div><h2 id="kylin-confirm-title">确认{{ actionText(plan.action) }} · {{ currentFeature?.name }}</h2></div><button class="icon-button" aria-label="取消操作" :disabled="busy" @click="closePlan"><Icon name="close" /></button></header>
      <p class="dialog-subtitle">核对目标与影响，确认后才会执行。预览有效期至 {{ new Date(plan.expiresAt).toLocaleTimeString() }}。</p>
      <div class="confirm-target"><Icon name="server" :size="23" /><div><strong class="wrap">{{ plan.target }}</strong><span>{{ currentFeature?.name }} · {{ actionText(plan.action) }}</span></div></div>
      <div class="impact-box"><Icon name="warning" :size="20" /><div><strong>本次操作的影响</strong><ul class="impacts"><li v-for="impact in plan.impacts" :key="impact">{{ impact }}</li></ul></div></div>
      <p v-for="operation in plan.serviceActions" :key="operation" class="service-action wrap">{{ operation }}</p>
      <details v-if="plan.backupId" class="command-details"><summary>查看文件内容与校验详情（{{ plan.changes.length }} 项）</summary><details v-for="change in plan.changes" :key="change.path"><summary class="wrap">{{ change.path }} · 权限 {{ change.mode }}</summary><p class="wrap">原状态 {{ change.beforeHash }}<br>目标状态 {{ change.afterHash }}</p><pre class="file-content">{{ change.content }}</pre></details><p class="wrap">{{ feature === 'patch' ? '安装记录 ID' : '备份 ID' }} {{ plan.backupId }}</p></details>
      <label v-if="feature === 'vnc' && action === 'DEPLOY'" class="dialog-field">本次 VNC 口令（恰好 8 个 ASCII 字符）<input v-model="vncPassword" type="password" minlength="8" maxlength="8" autocomplete="new-password" /></label>
      <footer class="dialog-footer"><span><Icon name="lock" :size="13" />{{ connection?.system.uid !== '0' ? '已验证的 sudo 密码自动复用；' : '' }}执行不自动重试</span><div class="button-row"><button class="button" autofocus :disabled="busy" @click="closePlan">取消</button><button class="button primary" :disabled="busy || (feature === 'vnc' && action === 'DEPLOY' && !/^[\x20-\x7e]{8}$/.test(vncPassword))" @click="approve">确认{{ actionText(plan.action) }}</button></div></footer>
    </dialog>
  </div>
</template>

<style scoped src="../assets/styles/kylin-workbench.css"></style>
<style scoped src="../assets/styles/security-ops.css"></style>
