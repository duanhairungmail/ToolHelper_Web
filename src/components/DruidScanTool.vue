<script setup>
import { computed, nextTick, ref, watch, watchEffect } from 'vue'
import Icon from './DruidIcon.vue'
import { useAppStore } from '../stores/app.js'
import { useDruidScan, druidColumns, druidLabel as label } from '../composables/useDruidScan.js'
import { countDruidStates, druidElapsed, druidRuleName, druidState, druidStates as stateMeta } from '../utils/druidPresentation.js'

const { mode, target, batch, username, password, capabilities, history, active, task, viewId, rows, detail, selected, error, notice,
  pending, available, running, busy, exportOpen, format, scope, includeDetails, columns, refresh, choose, start, cancel, clear,
  showDetail, download, copySuggestions } = useDruidScan()
const store = useAppStore()
const currentId = ref(''), filter = ref('all'), activeTab = ref('evidence'), expandedRule = ref(''), page = ref(1)
const modal = ref(''), dialog = ref(null), detailPending = ref(false)
const pageSize = 25
const pages = computed(() => Math.max(1, Math.ceil(rows.value.length / pageSize)))
const visibleRows = computed(() => rows.value.slice((Math.min(page.value, pages.value) - 1) * pageSize, Math.min(page.value, pages.value) * pageSize))
const current = computed(() => rows.value.find(row => row.targetId === currentId.value))
const currentDetail = computed(() => detail.value?.targetId === currentId.value ? detail.value : null)
const evidence = computed(() => currentDetail.value?.evidence || [])
const visibleEvidence = computed(() => evidence.value.filter(item => filter.value === 'all' || druidState(item.retest) === filter.value))
const counts = computed(() => countDruidStates(rows.value)), endpointCounts = computed(() => countDruidStates(evidence.value))
const ruleCount = computed(() => current.value?.totalRules ?? capabilities.value?.rules?.length ?? 0)
const progressPercent = computed(() => task.value?.total ? Math.min(100, Math.round(task.value.done / task.value.total * 100)) : 0)
const dialogOpen = computed(() => exportOpen.value || !!modal.value)
const dialogTitle = computed(() => exportOpen.value ? '导出检测报告' : modal.value === 'credential' ? '单组凭据验证' : '检测说明')
const viewedRunning = computed(() => ['QUEUED', 'RUNNING', 'CANCELLING'].includes(task.value?.status))
let detailRequest = 0

// 摘要不含证据，选择目标后通过原详情接口读取；迟到结果不能切回旧目标。
async function selectTarget(row) {
  const request = ++detailRequest
  currentId.value = row.targetId; filter.value = 'all'; expandedRule.value = ''; activeTab.value = 'evidence'
  detailPending.value = true
  await showDetail(row)
  if (request === detailRequest) detailPending.value = false
}
watch(viewId, () => { detailRequest++; currentId.value = ''; detailPending.value = false; page.value = 1 })
watch(() => rows.value.map(row => row.targetId).join(','), () => {
  if (!rows.value.some(row => row.targetId === currentId.value)) {
    currentId.value = ''
    if (rows.value.length) selectTarget(rows.value[0])
  }
})
watch(dialogOpen, async open => {
  await nextTick()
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
function changePage(offset) { page.value += offset }
watchEffect(() => {
  if (error.value) store.setStatus(`Druid：${error.value.message}`, 'error')
  else if (!available.value) store.setStatus('Druid：正在连接本机服务')
  else if (running.value) store.setStatus(`Druid：${label(active.value.status)} · ${active.value.done}/${active.value.total}`)
  else store.setStatus('Druid：本机服务已连接', 'success')
})
</script>

<template>
  <div class="druid-workspace">
    <header class="page-heading"><div><span class="eyebrow">DRUID SECURITY CHECK</span><h2>历史漏洞复测<span class="title-label">匿名基线独立记录</span></h2><p>从目标到证据，确认监控入口与敏感数据是否仍可匿名访问。</p></div><div class="heading-actions"><button class="button secondary" :disabled="pending" @click="refresh"><Icon name="refresh" :size="16" />刷新状态</button><button class="button secondary" @click="modal = 'help'"><Icon name="info" :size="16" />检测说明</button></div></header>

    <section class="target-panel surface" aria-label="检测目标">
      <div class="section-title"><span class="section-icon"><Icon name="scan" :size="20" /></span><div><h2>检测目标</h2><p>填写完整监控地址，开始一次匿名访问复测</p></div><span class="connection-label"><i :class="{ offline: !available }"></i>{{ available ? '本机服务已连接' : '本机服务不可用' }}</span></div>
      <div class="target-form"><div class="input-heading"><label :for="mode === 'single' ? 'target-url' : 'batch-urls'">目标 URL</label><div class="segmented"><button :class="{ selected: mode === 'single' }" :aria-pressed="mode === 'single'" :disabled="busy" @click="mode = 'single'">单目标</button><button :class="{ selected: mode === 'batch' }" :aria-pressed="mode === 'batch'" :disabled="busy" @click="mode = 'batch'">批量目标</button></div></div>
        <div class="target-entry"><div class="url-input" v-if="mode === 'single'"><Icon name="link" /><input id="target-url" v-model="target" :disabled="busy" maxlength="2048" placeholder="http://目标:端口/应用路径/druid/index.html" @keydown.enter="start(false)" /></div><textarea v-else id="batch-urls" v-model="batch" :disabled="busy" rows="3" maxlength="205000" placeholder="每行一个完整 HTTP / HTTPS URL"></textarea><button v-if="!running" class="button primary start-button" :disabled="busy || !available" @click="start(false)"><Icon name="scan" />开始检测<Icon name="arrow" :size="16" /></button><button v-else class="button stop-button" :disabled="pending || active?.status === 'CANCELLING'" @click="cancel"><Icon name="stop" />{{ active?.status === 'CANCELLING' ? '正在停止并清理…' : '停止检测' }}</button></div>
        <div class="target-help"><span><Icon name="info" :size="13" />支持监控根目录或 index.html，保留应用上下文路径</span><button class="text-button" :disabled="busy || !available || mode !== 'single'" @click="modal = 'credential'"><Icon name="lock" :size="13" />单组凭据验证<Icon name="chevron" :size="12" /></button></div>
      </div>
      <footer class="target-panel-footer"><span><Icon name="shield" :size="13" />{{ capabilities?.rules?.length ?? '—' }} 项只读规则</span><span>Java 直连 · TLS 校验开启</span><span>不修改目标配置</span></footer>
    </section>
    <p v-if="error" class="feedback danger" role="alert">{{ error.message }}<small>{{ error.code }}<template v-if="error.requestId"> · {{ error.requestId }}</template></small></p>
    <p v-if="notice" class="feedback notice" role="status">{{ notice }}</p>
    <p v-if="active && active.taskId !== viewId" class="active-task-note" role="status">另有任务{{ label(active.status) }}：{{ active.done }}/{{ active.total }} 个目标。<button class="text-button" @click="choose(active.taskId)">查看运行任务</button></p>

    <div class="overview" aria-label="检测结果概览">
      <div class="metric"><span class="metric-icon neutral"><Icon name="server" :size="21" /></span><div><span>已完成目标</span><strong>{{ task?.done || 0 }}<small>/ {{ task?.total || 0 }}</small></strong></div><span class="metric-note">当前查看任务</span></div>
      <div v-for="key in ['exposed', 'blocked', 'unknown']" :key="key" class="metric"><span class="metric-icon" :class="stateMeta[key].tone"><Icon :name="stateMeta[key].icon" :size="21" /></span><div><span>{{ stateMeta[key].label }}</span><strong>{{ counts[key] }}<small>个目标</small></strong></div></div>
    </div>

    <section class="results-panel surface" aria-label="检测结果">
      <header class="results-header"><div><h2>检测结果 <span class="count-bubble">{{ rows.length }}</span></h2><p>按目标查看复测结论与端点证据</p></div><div class="results-actions"><button class="text-button" :disabled="busy || !available || !history.length" @click="clear"><Icon name="trash" :size="15" />清空结果</button><button class="button secondary compact" :disabled="busy || !rows.length" @click="exportOpen = true"><Icon name="download" :size="15" />导出报告</button></div></header>
      <label class="history-bar"><span>内存任务记录</span><select :value="viewId" :disabled="pending || !history.length" @change="choose($event.target.value)"><option v-if="!history.length" value="">暂无记录</option><option v-for="item in history" :key="item.taskId" :value="item.taskId">{{ new Date(item.createdAt).toLocaleString('zh-CN', { hour12: false }) }} · {{ item.kind === 'CREDENTIAL' ? '单组凭据' : '匿名检测' }} · {{ label(item.status) }} · {{ item.done }}/{{ item.total }}</option></select></label>
      <div class="task-strip" role="status" aria-live="polite"><span class="task-dot" :class="{ running: viewedRunning }"></span><strong>{{ task ? label(task.status) : '等待检测' }}</strong><span>{{ task?.done || 0 }}/{{ task?.total || 0 }} 个目标</span><div class="progress-track"><i :style="{ width: progressPercent + '%' }"></i></div><span class="task-note">{{ task?.errorCode || '处理结束不表示所有目标无风险' }}</span></div>

      <div v-if="rows.length" class="results-layout">
        <aside class="target-list" aria-label="目标列表"><div class="list-caption">目标列表<span>{{ rows.length }} 项 · 已选 {{ selected.length }}</span></div>
          <div v-for="(row, index) in visibleRows" :key="row.targetId" class="target-list-entry"><input v-model="selected" type="checkbox" :value="row.targetId" :aria-label="`选择 ${row.target}`" /><button class="target-card" :class="{ active: currentId === row.targetId }" :aria-pressed="currentId === row.targetId" @click="selectTarget(row)"><div class="target-card-top"><span class="target-number">{{ String((Math.min(page, pages) - 1) * pageSize + index + 1).padStart(2, '0') }}</span><span class="status-badge" :class="stateMeta[druidState(row.retest)].tone"><i></i>{{ stateMeta[druidState(row.retest)].label }}</span></div><strong>{{ row.target }}</strong><div class="target-card-bottom"><span>{{ row.completedRules }}/{{ row.totalRules }} 规则 · {{ label(row.executionStatus) }}</span><span>{{ druidElapsed(row.elapsedMs) }}</span></div></button></div>
          <div class="list-pagination"><button class="icon-button" aria-label="上一页目标" :disabled="page <= 1" @click="changePage(-1)">‹</button><span>{{ Math.min(page, pages) }} / {{ pages }}</span><button class="icon-button" aria-label="下一页目标" :disabled="page >= pages" @click="changePage(1)">›</button></div><div class="list-footnote"><Icon name="info" :size="14" /><span>勾选目标用于导出；点击卡片查看详情。未完成或未知结果不能当作已修复。</span></div>
        </aside>

        <div v-if="current" class="result-detail">
          <div class="detail-heading"><span class="mini-label">当前目标</span><div><h3>{{ current.target }}</h3><span class="subtle-tag">{{ task?.kind === 'CREDENTIAL' ? '匿名基线 + 单组凭据' : '匿名基线' }}</span></div></div>
          <section class="conclusion-banner" :class="stateMeta[druidState(current.retest)].tone" aria-label="复测结论"><span class="conclusion-icon"><Icon :name="stateMeta[druidState(current.retest)].icon" :size="23" /></span><div><span>历史漏洞复测结论</span><h4>{{ current.retest?.conclusion || '缺少复测结论，请重新检测' }}</h4><p>{{ druidState(current.retest) === 'exposed' ? '页面暴露与数据暴露分别记录，请查看下方证据。' : druidState(current.retest) === 'blocked' ? '仅代表本次来源、路径及规则范围的结果，不等同于整体安全证明。' : '超时、路径未发现或未识别的响应不能判定为已修复。' }}</p></div></section>
          <div class="detail-metadata"><span><Icon name="scan" :size="14" />规则完成 <b>{{ current.completedRules }}/{{ ruleCount }}</b></span><span><Icon name="clock" :size="14" />耗时 <b>{{ druidElapsed(current.elapsedMs) }}</b></span><span><Icon name="lock" :size="14" />凭据 <b>{{ label(current.credentialStatus) }}</b></span><span class="rule-version">{{ task?.ruleVersion }}</span><span>识别 <b>{{ label(current.identification) }}</b></span><span>访问 <b>{{ label(current.accessStatus) }}</b></span><span>规则风险 <b>{{ label(current.severity) }}</b></span><span v-if="currentDetail">检测时间 <b>{{ new Date(currentDetail.checkedAt).toLocaleString('zh-CN', { hour12: false }) }}</b></span></div>
          <p v-if="currentDetail?.message" class="detail-message">{{ currentDetail.message }}</p>
          <div class="detail-tabs" role="tablist" aria-label="结果内容"><button :class="{ active: activeTab === 'evidence' }" role="tab" id="druid-evidence-tab" aria-controls="druid-evidence-panel" :aria-selected="activeTab === 'evidence'" @click="activeTab = 'evidence'">端点证据<span>{{ evidence.length }}</span></button><button :class="{ active: activeTab === 'advice' }" role="tab" id="druid-advice-tab" aria-controls="druid-advice-panel" :aria-selected="activeTab === 'advice'" @click="activeTab = 'advice'">整改建议</button></div>
          <div v-if="activeTab === 'evidence'" id="druid-evidence-panel" role="tabpanel" aria-labelledby="druid-evidence-tab">
            <div class="evidence-toolbar"><div class="filter-tabs"><button :class="{ active: filter === 'all' }" @click="filter = 'all'">全部 <span>{{ evidence.length }}</span></button><button v-for="key in ['exposed', 'blocked', 'unknown']" :key="key" :class="{ active: filter === key }" @click="filter = key">{{ stateMeta[key].label }} <span>{{ endpointCounts[key] }}</span></button></div><span>脱敏证据</span></div>
            <div v-if="detailPending" class="detail-loading" role="status">正在读取端点证据…</div>
            <div v-else-if="!currentDetail" class="detail-loading">端点证据尚未取得。<button class="text-button" :disabled="pending" @click="selectTarget(current)">重新读取</button></div>
            <div v-else class="evidence-table-wrap"><table class="evidence-table"><thead><tr><th>检查端点</th><th>HTTP</th><th>复测结果</th><th>证据</th><th></th></tr></thead><tbody><template v-for="item in visibleEvidence" :key="item.ruleId"><tr :class="{ 'expanded-row': expandedRule === item.ruleId }"><td><span class="endpoint-name"><Icon :name="item.path.includes('.html') ? 'monitor' : 'code'" :size="15" />{{ druidRuleName(item) }}</span><code :title="item.path">{{ item.method }} {{ item.path }}</code></td><td><span class="http-code" :class="{ 'http-ok': item.httpStatus === 200 }">{{ item.httpStatus || '—' }}</span></td><td><span class="status-badge" :class="stateMeta[druidState(item.retest)].tone"><i></i>{{ item.retest?.status === 'DATA_EXPOSED' ? '数据匿名暴露' : item.retest?.status === 'PAGE_EXPOSED' ? '页面匿名暴露' : item.retest?.status === 'PATH_NOT_FOUND' ? '路径未发现' : stateMeta[druidState(item.retest)].label }}</span><small class="response-class">{{ label(item.status) }}</small></td><td><span class="evidence-note">{{ item.message }}</span></td><td><button class="row-expand" :aria-label="`${expandedRule === item.ruleId ? '收起' : '查看'}${druidRuleName(item)}证据`" :aria-expanded="expandedRule === item.ruleId" @click="expandedRule = expandedRule === item.ruleId ? '' : item.ruleId"><Icon :name="expandedRule === item.ruleId ? 'down' : 'chevron'" :size="15" /></button></td></tr><tr v-if="expandedRule === item.ruleId" class="evidence-expansion"><td colspan="5"><div><strong>{{ item.retest?.conclusion || '缺少复测结论' }}</strong><p>{{ item.message }}</p><dl><div><dt>样本数量</dt><dd>{{ item.sampleCount }}</dd></div><div><dt>字段类别</dt><dd>{{ item.fields.join(' · ') || '无数据字段' }}</dd></div><div><dt>请求耗时</dt><dd>{{ druidElapsed(item.elapsedMs) }}</dd></div><div><dt>规则风险</dt><dd>{{ label(item.severity) }}</dd></div><div><dt>数据保留</dt><dd>不展示原始 SQL、Session 或 Cookie</dd></div></dl></div></td></tr></template><tr v-if="!visibleEvidence.length"><td colspan="5" class="empty-filter">当前目标没有此类证据</td></tr></tbody></table></div>
            <footer class="evidence-footer"><Icon name="shield" :size="13" /><span>仅展示字段类别与样本数，原始敏感数据不进入报告。</span><span>{{ visibleEvidence.length }} / {{ ruleCount }} 项</span></footer>
          </div>
          <div v-else id="druid-advice-panel" class="advice-panel" role="tabpanel" aria-labelledby="druid-advice-tab"><div class="advice-actions"><button class="text-button" :disabled="!capabilities" @click="copySuggestions">复制建议</button></div><div v-for="(item, index) in capabilities?.remediation || []" :key="item" class="advice-item"><span>{{ String(index + 1).padStart(2, '0') }}</span><p>{{ item }}</p></div><div class="advice-note"><Icon name="info" :size="16" />建议来自当前 Java 服务，需结合目标版本和代理拓扑核对；本工具不自动修复。</div></div>
        </div>
      </div>
      <div v-else class="empty-results"><span class="empty-icon"><Icon :name="viewedRunning ? 'scan' : 'shield'" :size="32" /></span><h3>{{ viewedRunning ? '正在检查目标' : '准备好开始复测' }}</h3><p>{{ viewedRunning ? '目标完成后将在这里显示结论与证据。' : '填写目标并开始检测；服务重启或结果过期后不会自动重发检测。' }}</p></div>
    </section>
    <footer class="page-footer"><span><Icon name="info" :size="14" />结果仅在本机服务内存保留 {{ capabilities?.retentionMinutes ?? '—' }} 分钟，重启清空。</span><span>ToolHelper / Security Operations</span></footer>
  </div>

  <dialog ref="dialog" class="druid-dialog" aria-labelledby="druid-dialog-title" @cancel.prevent="closeDialog" @click="($event.target === dialog) && closeDialog()"><header><span class="section-icon"><Icon :name="exportOpen ? 'download' : modal === 'credential' ? 'lock' : 'shield'" :size="22" /></span><button class="icon-button" aria-label="关闭弹窗" :disabled="pending" @click="closeDialog"><Icon name="close" /></button></header>
    <h2 id="druid-dialog-title">{{ dialogTitle }}</h2>
    <template v-if="exportOpen"><p class="modal-description">选择报告内容，保留每个目标的结论与脱敏证据。</p><div class="modal-fields"><label>文件格式<select v-model="format"><option value="xlsx">Excel 工作簿 (.xlsx)</option><option value="docx">Word 文档 (.docx)</option></select></label><label>导出范围<select v-model="scope"><option value="all">当前任务全部目标（{{ rows.length }}）</option><option value="selected">已选目标（{{ selected.length }}）</option></select></label></div><span class="field-caption">导出列（序号必选）</span><div class="column-options"><label v-for="column in druidColumns" :key="column[0]"><input v-model="columns" type="checkbox" :value="column[0]" :disabled="column[0] === 'index'" />{{ column[1] }}</label></div><label class="detail-option"><input v-model="includeDetails" type="checkbox" />附脱敏端点详情</label><div class="modal-note">仅导出已完成快照；未知或未完成检查不会写成安全。</div><p v-if="error" class="input-error" role="alert">{{ error.message }}</p><footer><button class="button secondary" :disabled="pending" @click="closeDialog">取消</button><button class="button primary" :disabled="busy" @click="download"><Icon name="download" :size="16" />{{ pending ? '正在生成…' : '生成文件' }}</button></footer></template>
    <template v-else-if="modal === 'credential'"><p class="modal-description">独立执行匿名基线，再验证指定的一组 Druid 凭据；登录成功不会覆盖匿名暴露结论。</p><div class="modal-note">目标：{{ target || '尚未填写' }}。Druid 与业务系统不一定共用账号。</div><form @submit.prevent="verifyCredential"><label class="modal-label">Druid 用户名<input v-model="username" required maxlength="256" :disabled="busy" autocomplete="off" /></label><label class="modal-label">Druid 密码<input v-model="password" type="password" required maxlength="2048" :disabled="busy" autocomplete="new-password" /></label><p class="modal-description">密码发起后立即清空，不保存、不写报告；HTTP 明文传输会单独确认。无字典、不自动重试。</p><p v-if="error" class="input-error" role="alert">{{ error.message }}</p><footer><button type="button" class="button secondary" :disabled="pending" @click="closeDialog">取消</button><button class="button primary" type="submit" :disabled="busy || !available">验证指定凭据</button></footer></form></template>
    <template v-else><p class="modal-description">复测历史 Druid 未授权漏洞，检查固定监控页面及 SQL、Session 等端点能否匿名访问，不覆盖全部 CVE。</p><div class="help-items"><p><span class="status-badge danger">仍有暴露</span>页面或数据仍可匿名访问；两类证据分别记录。</p><p><span class="status-badge success">本次已拦截</span>全部检查端点的匿名访问明确被拦截。</p><p><span class="status-badge warning">无法判断</span>超时、路径未发现、未执行或响应未识别，不能认定已修复。</p></div><div v-if="capabilities" class="modal-note">{{ capabilities.ruleVersion }} · 最多 {{ capabilities.limits.maxTargets }} 目标 · {{ capabilities.limits.concurrency }} 并发/同源串行 · 请求 {{ capabilities.limits.requestSeconds }} 秒/目标 {{ capabilities.limits.targetSeconds }} 秒 · 每目标最多 {{ capabilities.limits.maxRequests }} 次请求。<br>Java 服务直连目标，不沿用插件下载代理。业务登录拦截不代表 Druid 内部鉴权已修复。</div><footer><button class="button primary" @click="closeDialog">知道了</button></footer></template>
  </dialog>
</template>

<style scoped src="../assets/styles/druid-workbench.css"></style>
