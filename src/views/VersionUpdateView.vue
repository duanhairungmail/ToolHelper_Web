<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import Icon from '@/components/NavigationIcon.vue'
import ReleaseNotes from '@/components/ReleaseNotes'
import { appVersion, installedNotes } from '@/config/version'
import { appUpdateApi } from '@/api/appUpdate'

const checking = ref(false)
const mutating = ref(false)
const outcomeUnknown = ref(false)
const serviceVersion = ref(null)
const requestScope = new AbortController()
const signal = requestScope.signal
const checkResult = ref(null)
const showLatest = ref(false)
const task = ref(null)
const errorMessage = ref('')
let pollTimer
const isBusy = computed(() => ['QUEUED', 'DOWNLOADING', 'VERIFYING', 'EXTRACTING'].includes(task.value?.status))
const versionsMatch = computed(() => serviceVersion.value === appVersion)
const currentVersion = computed(() => serviceVersion.value || appVersion)
const latestVersion = computed(() => checkResult.value?.latestVersion)
const differentRelease = computed(() => latestVersion.value && latestVersion.value !== currentVersion.value)
const notesVersion = computed(() => showLatest.value && differentRelease.value ? latestVersion.value : currentVersion.value)
const notes = computed(() => {
  // 同版本优先展示检查返回的完整说明；离线或正文为空时只使用匹配版本的随包说明。
  const remote = checkResult.value?.releaseNotes?.trim()
  if (notesVersion.value === latestVersion.value && remote) return remote
  return notesVersion.value === appVersion ? installedNotes : ''
})
const taskBlocksDownload = computed(() => task.value && !['FAILED', 'INTERRUPTED', 'SUCCEEDED'].includes(task.value.status))
const progress = computed(() => {
  if (!task.value?.totalBytes) return 0
  return Math.min(100, Math.floor(task.value.downloadedBytes / task.value.totalBytes * 100))
})

async function checkUpdate() {
  if (checking.value || mutating.value) return
  checking.value = true
  errorMessage.value = ''
  checkResult.value = null
  showLatest.value = false
  try {
    checkResult.value = await appUpdateApi.check(signal)
    serviceVersion.value = checkResult.value.currentVersion
    showLatest.value = checkResult.value.updateAvailable
  }
  catch (error) { errorMessage.value = error.message || '检查更新失败，请确认本机服务与网络状态。' }
  finally { checking.value = false }
}

async function downloadUpdate() {
  if (!checkResult.value?.updateAvailable || !checkResult.value?.selectionId || taskBlocksDownload.value || !versionsMatch.value || outcomeUnknown.value || mutating.value) return
  if (!window.confirm(`将下载 ToolHelper_Web ${checkResult.value.latestVersion} 完整安装包。下载不会修改当前安装，是否继续？`)) return
  await submitUpdate(() => appUpdateApi.download(checkResult.value.selectionId, signal))
}

function pollTask() {
  clearTimeout(pollTimer)
  if (signal.aborted || !task.value?.taskId || !['QUEUED', 'DOWNLOADING', 'VERIFYING', 'EXTRACTING'].includes(task.value.status)) return
  pollTimer = setTimeout(async () => {
    try { task.value = await appUpdateApi.task(task.value.taskId, signal) }
    catch (error) {
      if (!signal.aborted) errorMessage.value = error.message || '无法读取更新状态，请核对后再操作。'
      return
    }
    pollTask()
  }, 1000)
}

async function applyUpdate() {
  if (task.value?.status !== 'READY_TO_APPLY' || !versionsMatch.value || mutating.value || outcomeUnknown.value) return
  if (!window.confirm(`即将关闭本机服务并重启 ToolHelper_Web 至 ${task.value.version}。请先结束所有工具任务及串口、MQTT 会话。确认后工作台会短暂断开，是否应用？`)) return
  await submitUpdate(() => appUpdateApi.apply(task.value.taskId, signal))
}

async function submitUpdate(submit) {
  mutating.value = true
  errorMessage.value = ''
  try { task.value = await submit(); pollTask() }
  catch (error) {
    outcomeUnknown.value = error.code === 'REQUEST_OUTCOME_UNKNOWN'
    errorMessage.value = error.message || '更新请求失败，请核对任务状态。'
  } finally { mutating.value = false }
}

async function refreshTask() {
  try {
    const state = await appUpdateApi.status(signal)
    serviceVersion.value = state.currentVersion
    task.value = state.tasks[0] || null
    outcomeUnknown.value = false
    errorMessage.value = ''
    pollTask()
  } catch (error) { if (!signal.aborted) errorMessage.value = error.message || '无法读取更新结果。' }
}

onMounted(refreshTask)
onBeforeUnmount(() => {
  requestScope.abort()
  clearTimeout(pollTimer)
})
</script>

<template>
  <div class="version-page">
    <div class="version-grid">
      <section class="version-card installed-card" aria-labelledby="installed-heading">
        <span class="card-icon"><Icon name="monitor" :size="22" /></span>
        <h2 id="installed-heading">{{ serviceVersion ? '已安装版本' : '当前版本' }}</h2>
        <p class="version-number">v{{ currentVersion }}</p>
        <p v-if="serviceVersion && !versionsMatch" class="version-message error-message">
          前端版本 v{{ appVersion }} 与本机服务版本不一致，已禁止继续更新。
        </p>
      </section>

      <section class="version-card" aria-labelledby="check-heading">
        <div class="card-heading">
          <span class="card-icon"><Icon name="clock" :size="22" /></span>
          <h2 id="check-heading">检查更新</h2>
          <button class="btn btn-secondary" type="button" :disabled="checking || mutating || isBusy || task?.status === 'APPLYING'" @click="checkUpdate">
            {{ checking ? '检查中…' : '检查更新' }}
          </button>
        </div>
        <p id="check-status" class="version-message" role="status">
          {{ errorMessage || checkResult?.message || (checking ? '正在查询 GitHub 正式版…' : '点击“检查更新”查询 GitHub 最新正式版。') }}
        </p>
        <button v-if="errorMessage || task?.status === 'APPLYING'" class="btn btn-secondary status-button" type="button" :disabled="mutating" @click="refreshTask">核对更新状态</button>
        <div v-if="checkResult" class="release-summary">
          <p>最新正式版：<strong>v{{ checkResult.latestVersion }}</strong></p>
          <p>发布时间：{{ checkResult.publishedAt || '未提供' }}</p>
          <p v-if="checkResult.packageBytes">安装包大小：{{ (checkResult.packageBytes / 1024 / 1024).toFixed(1) }} MiB</p>
          <button v-if="checkResult.updateAvailable && checkResult.installSupported && versionsMatch"
            class="btn btn-primary" type="button" :disabled="mutating || taskBlocksDownload || outcomeUnknown" @click="downloadUpdate">下载并校验更新</button>
          <p v-else-if="checkResult.updateAvailable && !checkResult.installSupported" class="unsupported-note">当前安装不满足自动更新条件，请从官方 Release 手动下载完整 ZIP。</p>
        </div>
      </section>
    </div>

    <section class="version-card notes-card" aria-labelledby="notes-heading">
      <div class="card-heading">
        <span class="card-icon"><Icon name="code" :size="22" /></span>
        <h2 id="notes-heading">更新说明</h2>
        <div v-if="differentRelease" class="notes-switch" role="group" aria-label="选择说明版本">
          <button type="button" :aria-pressed="!showLatest" @click="showLatest = false">当前版本 v{{ currentVersion }}</button>
          <button type="button" :aria-pressed="showLatest" @click="showLatest = true">最新正式版 v{{ latestVersion }}</button>
        </div>
        <span v-else class="notes-version">v{{ notesVersion }}</span>
      </div>
      <ReleaseNotes v-if="notes" :source="notes" />
      <p v-else class="version-message">v{{ notesVersion }} 未提供更新说明。</p>
    </section>

    <section v-if="task" class="version-card" aria-labelledby="task-heading">
      <div class="card-heading"><h2 id="task-heading">更新任务</h2><span class="task-status">{{ task.status }}</span></div>
      <p class="version-message" role="status">{{ task.message }}</p>
      <div v-if="isBusy || task.status === 'READY_TO_APPLY'" class="progress-area">
        <progress :value="progress" max="100" aria-label="更新包下载进度" />
        <span>{{ progress }}%（{{ task.downloadedBytes }} / {{ task.totalBytes }} 字节）</span>
      </div>
      <button v-if="task.status === 'READY_TO_APPLY'" class="btn btn-primary" type="button" :disabled="mutating || !versionsMatch || outcomeUnknown" @click="applyUpdate">应用更新并重启</button>
      <p v-if="task.status === 'APPLYING'" class="unsupported-note">更新已交给启动器执行。此页面会暂时断开；只有新服务通过健康检查后才算成功。</p>
      <p v-if="task.errorCode" class="error-message">{{ task.errorCode }}：{{ task.message }}</p>
    </section>
  </div>
</template>

<style scoped>
.version-page { display:grid; gap:18px; max-width:1040px; margin-inline:auto; }
.version-grid { display:grid; grid-template-columns:minmax(200px, 1fr) minmax(0, 2fr); gap:18px; }
.version-card { min-width:0; padding:24px; border:1px solid var(--border); border-radius:14px; background:var(--surface); }
.installed-card { background:linear-gradient(155deg, var(--surface) 50%, var(--surface-warm) 100%); }
.card-icon { display:grid; flex:none; place-items:center; width:42px; height:42px; border-radius:10px; color:var(--accent); background:var(--surface-warm); }
.card-heading { display:flex; align-items:center; flex-wrap:wrap; gap:10px; }
.version-card h2 { margin:0; font-size:var(--text-base); }
.installed-card h2 { margin-top:16px; }
.version-number { margin:8px 0 0; font:650 clamp(28px, 3.5vw, 44px)/1.15 var(--font-mono); letter-spacing:-.04em; overflow-wrap:anywhere; }
.card-heading .btn { margin-left:auto; min-height:38px; }
.version-message { margin:16px 0 0; padding:16px; border:1px solid var(--border-soft); border-radius:9px; background:var(--bg); color:var(--fg-2); font-size:var(--text-sm); line-height:1.6; }
.release-summary p { margin:12px 0; color:var(--fg-2); }
.status-button, .release-summary .btn, .version-card > .btn { margin-top:14px; }
.notes-version, .notes-switch button { border:0; border-radius:6px; padding:5px 10px; background:var(--bg); color:var(--fg-2); font-weight:600; overflow-wrap:anywhere; }
.notes-switch { display:flex; flex-wrap:wrap; gap:6px; margin-left:auto; }
.notes-switch button:hover, .notes-switch [aria-pressed=true], .notes-version { background:var(--surface-warm); color:var(--accent); }
.release-notes { margin-top:16px; padding-top:18px; border-top:1px solid var(--border-soft); color:var(--fg-2); font-size:var(--text-sm); line-height:1.8; overflow-wrap:anywhere; }
.release-notes :deep(:is(h3,h4,h5,h6)) { margin:22px 0 8px; color:var(--fg); font-size:16px; line-height:1.5; }
.release-notes :deep(h3) { font-size:19px; }
.release-notes :deep(:is(p,ul,ol,pre)) { margin:10px 0; }
.release-notes :deep(p) { white-space:pre-line; }
.release-notes :deep(:is(ul,ol)) { padding-left:1.6em; }
.release-notes :deep(li + li) { margin-top:6px; }
.release-notes :deep(li::marker) { color:var(--accent); }
.release-notes :deep(strong) { color:var(--fg); }
.release-notes :deep(code) { font: .93em/1.6 var(--font-mono); }
.release-notes :deep(:not(pre) > code) { padding:2px 5px; background:var(--surface-warm); color:#214da0; border-radius:4px; }
.release-notes :deep(pre) { padding:12px 16px; background:#172033; color:#edf1f6; border-radius:8px; white-space:pre-wrap; }
.release-notes :deep(> :first-child) { margin-top:0; }
.release-notes :deep(> :last-child) { margin-bottom:0; }
.progress-area { display:grid; gap:8px; margin-top:14px; color:var(--fg-2); font-size:var(--text-sm); }
.progress-area progress { width:100%; height:12px; accent-color:var(--accent); }
.task-status { margin-left:auto; font:600 var(--text-xs)/1 var(--font-mono); }
.error-message { color:var(--danger, #b42318); }
.unsupported-note { margin-top:12px; color:var(--fg-2); font-size:var(--text-sm); line-height:1.6; }
.btn:disabled { cursor:not-allowed; opacity:.6; }
@media (max-width:720px) { .version-grid { grid-template-columns:minmax(0, 1fr); } .version-card { padding:16px; } }
</style>
