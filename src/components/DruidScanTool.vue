<script setup>
import { computed, nextTick, ref, watch, watchEffect } from 'vue'
import DruidEvidenceTable from './DruidEvidenceTable.vue'
import Icon from './DruidIcon.vue'
import { useAppStore } from '../stores/app.js'
import { useDruidScan, druidColumns, druidLabel as label } from '../composables/useDruidScan.js'
import { druidState, druidStates as stateMeta } from '../utils/druidPresentation.js'

const { mode, target, batch, username, password, capabilities, history, active, task, viewId, rows, detail, selected, error, notice,
  pending, available, running, busy, exportOpen, format, scope, includeDetails, columns, refresh, choose, start, cancel, clear,
  showDetail, download, copySuggestions } = useDruidScan()
const store = useAppStore()
const currentId = ref(''), page = ref(1)
const modal = ref(''), dialog = ref(null), detailPending = ref(false)
const pageSize = 25
const pages = computed(() => Math.max(1, Math.ceil(rows.value.length / pageSize)))
const visibleRows = computed(() => rows.value.slice((Math.min(page.value, pages.value) - 1) * pageSize, Math.min(page.value, pages.value) * pageSize))
const current = computed(() => rows.value.find(row => row.targetId === currentId.value))
function pickMobileTarget(id) {
  const row = rows.value.find(item => item.targetId === id)
  if (!row) return
  page.value = Math.floor(rows.value.indexOf(row) / pageSize) + 1
  selectTarget(row)
}
const currentDetail = computed(() => detail.value?.targetId === currentId.value ? detail.value : null)
const ruleCount = computed(() => current.value?.totalRules ?? capabilities.value?.rules?.length ?? 0)
const progressPercent = computed(() => task.value?.total ? Math.min(100, Math.round(task.value.done / task.value.total * 100)) : 0)
const dialogOpen = computed(() => exportOpen.value || !!modal.value)
const dialogTitle = computed(() => exportOpen.value ? '导出检测报告' : ({ credential: '单组凭据验证', settings: '检测设置', advice: '整改建议' })[modal.value] || '检测说明')
const viewedRunning = computed(() => ['QUEUED', 'RUNNING', 'CANCELLING'].includes(task.value?.status))
let detailRequest = 0

// 摘要不含证据，选择目标后通过原详情接口读取；迟到结果不能切回旧目标。
async function selectTarget(row) {
  const request = ++detailRequest
  currentId.value = row.targetId
  detailPending.value = true
  await showDetail(row)
  if (request === detailRequest) detailPending.value = false
}
watch(viewId, () => { detailRequest++; currentId.value = ''; detailPending.value = false; page.value = 1 })
watch([viewId, rows], () => {
  if (task.value?.taskId !== viewId.value) return
  if (!rows.value.some(row => row.targetId === currentId.value)) {
    currentId.value = ''
    page.value = 1
    if (rows.value.length) selectTarget(rows.value[0])
  }
})
watch(dialogOpen, async open => {
  await nextTick()
  if (!dialog.value) return
  if (open && !dialog.value.open) dialog.value.showModal()
  else if (!open && dialog.value.open) dialog.value.close()
})
function closeDialog() {
  if (pending.value) return
  exportOpen.value = false; modal.value = ''; username.value = ''; password.value = ''
}
async function verifyCredential() {
  const previousTask = viewId.value
  await start(true)
  // HTTP 确认取消或校验失败时保留表单；提交成功后关闭，凭据不会带入其他目标。
  if (!error.value && viewId.value !== previousTask && task.value?.kind === 'CREDENTIAL') closeDialog()
}
function changePage(offset) {
  page.value += offset
  selectTarget(visibleRows.value[0])
}
async function submitSettings() {
  const previousTask = viewId.value
  await start(false)
  if (viewId.value && viewId.value !== previousTask) closeDialog()
}
watchEffect(() => {
  if (error.value) store.setStatus(`Druid：${error.value.message}`, 'error')
  else if (!available.value) store.setStatus('Druid：正在连接本机服务')
  else if (running.value) store.setStatus(`Druid：${label(active.value.status)} · ${active.value.done}/${active.value.total}`)
  else store.setStatus('Druid：本机服务已连接', 'success')
})
</script>

<template>
  <div class="ops druid-workspace">
    <header class="ops-heading">
      <h1>Druid 漏洞检测</h1>
      <span class="ops-connection" :class="{ online: available }"><i></i>{{ available ? '本机服务已连接' : '本机服务未连接' }}</span>
      <div class="ops-actions">
        <button class="icon-button" aria-label="刷新状态" title="刷新状态" :disabled="pending" @click="refresh"><Icon name="refresh" /></button>
        <button class="icon-button" aria-label="检测说明" title="检测说明" @click="modal = 'help'"><Icon name="info" /></button>
        <button class="button secondary" :disabled="busy || !rows.length" @click="exportOpen = true"><Icon name="download" :size="16" />导出报告</button>
        <button v-if="!running" class="button primary" :disabled="busy || !available" @click="modal = 'settings'"><Icon name="scan" />开始检测</button>
        <button v-else class="button stop-button" :disabled="pending || active?.status === 'CANCELLING'" @click="cancel"><Icon name="stop" />{{ active?.status === 'CANCELLING' ? '正在停止并清理…' : '停止检测' }}</button>
      </div>
    </header>
    <p v-if="error" class="feedback danger" role="alert">{{ error.message }}<small>{{ error.code }}<template v-if="error.requestId"> · {{ error.requestId }}</template></small></p>
    <p v-if="notice" class="feedback notice" role="status">{{ notice }}</p>
    <p v-if="active && active.taskId !== viewId" class="active-task-note" role="status">另有任务{{ label(active.status) }}：{{ active.done }}/{{ active.total }} 个目标。<button class="text-button" @click="choose(active.taskId)">查看运行任务</button></p>
    <div v-if="viewedRunning || task?.errorCode" class="task-strip" role="status">
      {{ label(task.status) }} · {{ task.done }}/{{ task.total }} 个目标
      <progress :value="progressPercent" max="100" />{{ task.errorCode || progressPercent + '%' }}
    </div>
    <div class="ops-grid">
      <aside class="ops-stack">
        <section class="ops-sheet ops-rail">
          <header>
            <h3>检测目标</h3>
            <button class="text-button" :disabled="busy || !available || !history.length" @click="clear"><Icon name="trash" :size="15" />清空结果</button>
          </header>
          <template v-if="rows.length">
            <div class="ops-menu" :key="page">
              <div class="target-row" v-for="row in visibleRows" :key="row.targetId">
                <input v-model="selected" type="checkbox" :value="row.targetId" :aria-label="'选择导出 ' + row.target" />
                <button class="ops-choice" :aria-pressed="currentId === row.targetId" @click="selectTarget(row)">
                  <span class="ops-tile"><Icon name="server" /></span>
                  <span class="target-label">
                    <b :title="row.target">{{ row.target }}</b>
                    <span class="ops-status" :class="stateMeta[druidState(row.retest)].tone">{{ stateMeta[druidState(row.retest)].label }}</span>
                  </span>
                </button>
              </div>
            </div>
            <div class="ops-mobile">
              <select aria-label="切换检测目标" :value="currentId" @change="pickMobileTarget($event.target.value)">
                <option v-for="row in rows" :key="row.targetId" :value="row.targetId">{{ row.target }} · {{ stateMeta[druidState(row.retest)].label }}</option>
              </select>
              <label v-if="current"><input v-model="selected" type="checkbox" :value="currentId" />选入报告</label>
            </div>
            <div v-if="pages > 1" class="pagination ops-desktop">
              <button class="icon-button" aria-label="上一页目标" :disabled="page <= 1" @click="changePage(-1)">‹</button>
              {{ page }} / {{ pages }}
              <button class="icon-button" aria-label="下一页目标" :disabled="page >= pages" @click="changePage(1)">›</button>
            </div>
            <small class="selection">勾选目标用于导出 · 已选 {{ selected.length }} / {{ rows.length }}</small>
          </template>
          <p v-else class="ops-empty">{{ viewedRunning ? '等待目标完成' : '暂无检测结果' }}</p>
        </section>
        <section class="ops-sheet history">
          <h3><Icon name="clock" :size="16" />任务记录</h3>
      <label class="history-bar"><select aria-label="任务记录" :value="viewId" :disabled="pending || !history.length" @change="choose($event.target.value)"><option v-if="!history.length" value="">暂无记录</option><option v-for="item in history" :key="item.taskId" :value="item.taskId">{{ new Date(item.createdAt).toLocaleString('zh-CN', { hour12: false }) }} · {{ item.kind === 'CREDENTIAL' ? '单组凭据' : '匿名检测' }} · {{ label(item.status) }} · {{ item.done }}/{{ item.total }}</option></select></label>
          <small>结果在本机保留 {{ capabilities?.retentionMinutes ?? '—' }} 分钟，服务重启清空。</small>
        </section>
      </aside>
      <section v-if="current" :key="current.targetId" class="ops-sheet result-detail" aria-label="检测结果">
        <header class="ops-head">
          <div>
            <h2>{{ current.target }}</h2>
            <small>{{ task?.kind === 'CREDENTIAL' ? '匿名基线 + 单组凭据' : '匿名复测' }} · {{ label(current.executionStatus) }} · {{ current.completedRules }}/{{ ruleCount }} 个端点</small>
          </div>
          <span class="status-badge" :class="stateMeta[druidState(current.retest)].tone"><i></i>{{ stateMeta[druidState(current.retest)].label }}</span>
        </header>
        <div class="result-info">
          <details>
            <summary>{{ current.retest?.conclusion || '缺少复测结论，无法判断' }}</summary>
            <p>{{ currentDetail?.message }}</p>
            <p>识别：{{ label(current.identification) }} · 访问：{{ label(current.accessStatus) }} · 凭据：{{ label(current.credentialStatus) }} · 风险：{{ label(current.severity) }}</p>
            <small v-if="currentDetail">{{ new Date(currentDetail.checkedAt).toLocaleString('zh-CN', { hour12: false }) }} · {{ task?.ruleVersion }}</small>
          </details>
          <button class="text-button" @click="modal = 'advice'">整改建议</button>
        </div>
            <div v-if="detailPending" class="ops-empty" role="status">正在读取端点证据…</div>
            <div v-else-if="!currentDetail" class="ops-empty">端点证据尚未取得。<button class="text-button" :disabled="pending" @click="selectTarget(current)">重新读取</button></div>
        <DruidEvidenceTable v-else :evidence="currentDetail.evidence || []" />
      </section>
      <div v-else class="ops-sheet empty-results"><span class="empty-icon"><Icon :name="viewedRunning ? 'scan' : 'shield'" :size="32" /></span><h3>{{ viewedRunning ? '正在检查目标' : '准备好开始复测' }}</h3><p>{{ viewedRunning ? '目标完成后将在这里显示结论与证据。' : '点击“开始检测”填写目标，或从任务记录中选择已有结果。' }}</p></div>
    </div>
  </div>

  <dialog ref="dialog" class="druid-dialog" aria-labelledby="druid-dialog-title" @cancel.prevent="closeDialog" @click="($event.target === dialog) && closeDialog()"><header><span class="section-icon"><Icon :name="exportOpen ? 'download' : modal === 'credential' ? 'lock' : 'shield'" :size="22" /></span><button class="icon-button" aria-label="关闭弹窗" :disabled="pending" @click="closeDialog"><Icon name="close" /></button></header>
    <h2 id="druid-dialog-title">{{ dialogTitle }}</h2>
    <template v-if="exportOpen"><p class="modal-description">选择报告内容，保留每个目标的结论与脱敏证据。</p><div class="modal-fields"><label>文件格式<select v-model="format"><option value="xlsx">Excel 工作簿 (.xlsx)</option><option value="docx">Word 文档 (.docx)</option></select></label><label>导出范围<select v-model="scope"><option value="all">当前任务全部目标（{{ rows.length }}）</option><option value="selected">已选目标（{{ selected.length }}）</option></select></label></div><span class="field-caption">导出列（序号必选）</span><div class="column-options"><label v-for="column in druidColumns" :key="column[0]"><input v-model="columns" type="checkbox" :value="column[0]" :disabled="column[0] === 'index'" />{{ column[1] }}</label></div><label class="detail-option"><input v-model="includeDetails" type="checkbox" />附脱敏端点详情</label><div class="modal-note">仅导出已完成快照；未知或未完成检查不会写成安全。</div><p v-if="error" class="input-error" role="alert">{{ error.message }}</p><footer><button class="button secondary" :disabled="pending" @click="closeDialog">取消</button><button class="button primary" :disabled="busy" @click="download"><Icon name="download" :size="16" />{{ pending ? '正在生成…' : '生成文件' }}</button></footer></template>
    <template v-else-if="modal === 'settings'">
      <div class="target-form"><div class="input-heading"><label :for="mode === 'single' ? 'target-url' : 'batch-urls'">目标 URL</label><div class="segmented"><button :class="{ selected: mode === 'single' }" :aria-pressed="mode === 'single'" :disabled="busy" @click="mode = 'single'">单目标</button><button :class="{ selected: mode === 'batch' }" :aria-pressed="mode === 'batch'" :disabled="busy" @click="mode = 'batch'">批量目标</button></div></div>
        <div class="target-entry"><div class="url-input" v-if="mode === 'single'"><Icon name="link" /><input id="target-url" v-model="target" :disabled="busy" maxlength="2048" placeholder="http://目标:端口/应用路径/druid/index.html" @keydown.enter="submitSettings" /></div><textarea v-else id="batch-urls" v-model="batch" :disabled="busy" rows="3" maxlength="205000" placeholder="每行一个完整 HTTP / HTTPS URL"></textarea></div>
        <div class="target-help"><span><Icon name="info" :size="13" />支持监控根目录或 index.html，保留应用上下文路径</span><button class="text-button" :disabled="busy || !available || mode !== 'single'" @click="modal = 'credential'"><Icon name="lock" :size="13" />单组凭据验证<Icon name="chevron" :size="12" /></button></div>
      </div>
      <p v-if="error" class="input-error" role="alert">{{ error.message }}</p>
      <footer>
        <button class="button secondary" :disabled="pending" @click="closeDialog">取消</button>
        <button class="button primary" :disabled="busy || !available" @click="submitSettings">开始检测</button>
      </footer>
    </template>
          <div v-else-if="modal === 'advice'" class="advice-panel"><div class="advice-actions"><button class="text-button" :disabled="!capabilities" @click="copySuggestions">复制建议</button></div><div v-for="(item, index) in capabilities?.remediation || []" :key="item" class="advice-item"><span>{{ String(index + 1).padStart(2, '0') }}</span><p>{{ item }}</p></div><div class="advice-note"><Icon name="info" :size="16" />建议来自当前 Java 服务，需结合目标版本和代理拓扑核对；本工具不自动修复。</div></div>
    <template v-else-if="modal === 'credential'"><p class="modal-description">独立执行匿名基线，再验证指定的一组 Druid 凭据；登录成功不会覆盖匿名暴露结论。</p><div class="modal-note">目标：{{ target || '尚未填写' }}。Druid 与业务系统不一定共用账号。</div><form @submit.prevent="verifyCredential"><label class="modal-label">Druid 用户名<input v-model="username" required maxlength="256" :disabled="busy" autocomplete="off" /></label><label class="modal-label">Druid 密码<input v-model="password" type="password" required maxlength="2048" :disabled="busy" autocomplete="new-password" /></label><p class="modal-description">密码发起后立即清空，不保存、不写报告；HTTP 明文传输会单独确认。无字典、不自动重试。</p><p v-if="error" class="input-error" role="alert">{{ error.message }}</p><footer><button type="button" class="button secondary" :disabled="pending" @click="closeDialog">取消</button><button class="button primary" type="submit" :disabled="busy || !available">验证指定凭据</button></footer></form></template>
    <template v-else><p class="modal-description">复测历史 Druid 未授权漏洞，检查固定监控页面及 SQL、Session 等端点能否匿名访问，不覆盖全部 CVE。</p><div class="help-items"><p><span class="status-badge danger">仍有暴露</span>页面或数据仍可匿名访问；两类证据分别记录。</p><p><span class="status-badge success">本次已拦截</span>全部检查端点的匿名访问明确被拦截。</p><p><span class="status-badge warning">无法判断</span>超时、路径未发现、未执行或响应未识别，不能认定已修复。</p></div><div v-if="capabilities" class="modal-note">{{ capabilities.ruleVersion }} · 最多 {{ capabilities.limits.maxTargets }} 目标 · {{ capabilities.limits.concurrency }} 并发/同源串行 · 请求 {{ capabilities.limits.requestSeconds }} 秒/目标 {{ capabilities.limits.targetSeconds }} 秒 · 每目标最多 {{ capabilities.limits.maxRequests }} 次请求。<br>Java 服务直连目标，不沿用插件下载代理。业务登录拦截不代表 Druid 内部鉴权已修复。</div><footer><button class="button primary" @click="closeDialog">知道了</button></footer></template>
  </dialog>
</template>

<style scoped src="../assets/styles/druid-workbench.css"></style>
<style scoped src="../assets/styles/security-ops.css"></style>
