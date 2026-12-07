<script setup>
import { computed, ref } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { useNodeRed } from '@/composables/useNodeRed'

const { status, error, notice, task, pending, iframe, editor, ready, dirty, workspace, canEdit, deploying,
  deploymentState, logs, update, port, httpKey, statusUnknown, load, connect, command, action, checkUpdate, loadLogs, showHttpKey } = useNodeRed()
const settings = ref(false), deployType = ref('full')
const engineLabel = computed(() => statusUnknown.value ? '状态未知' : ({ RUNNING: '引擎运行中', STOPPED: '引擎已停止',
  STARTING: '引擎启动中', ORPHANED: '受管进程等待停止后恢复', OWNERSHIP_UNKNOWN: '进程归属待核对', UNKNOWN: '引擎状态未知' }[status.value?.engine] || '正在读取状态'))
const stopped = computed(() => status.value?.engine === 'STOPPED' && !statusUnknown.value)
onBeforeRouteLeave(() => !editor.value || dirty.value === false || window.confirm('存在未部署修改或状态未同步，离开将关闭当前编辑器。是否继续？'))
</script>

<template>
  <section class="nr-workbench" aria-label="Node-RED编排工作台">
    <div class="nr-toolbar">
      <div class="nr-workspace"><span class="nr-mark">FLOW</span><strong>{{ workspace }}</strong>
        <span class="badge" :class="{ warn: dirty !== false }">{{ dirty === true ? '未部署' : dirty === false ? '无未部署修改' : '状态未同步' }}</span>
      </div>
      <div class="button-row">
        <button class="btn btn-secondary" :disabled="!canEdit" @click="action('import')">导入</button>
        <button class="btn btn-secondary" :disabled="!canEdit" @click="action('export')">导出</button>
        <button class="btn btn-secondary" :disabled="!canEdit" @click="action('debug')">Debug</button>
        <select v-model="deployType" class="input nr-deploy-type" aria-label="部署范围" :disabled="!canEdit || deploying">
          <option value="full">全部流程</option><option value="flows">修改的流程</option><option value="nodes">修改的节点</option>
        </select>
        <button class="btn btn-primary" :disabled="!canEdit || deploying || dirty !== true" @click="action('deploy', deployType)">{{ deploying ? '等待结果…' : '部署' }}</button>
        <button class="btn btn-secondary" @click="settings = true">设置</button>
      </div>
    </div>
    <div class="nr-status"><span :class="{ 'nr-live': ready }">● {{ engineLabel }} · {{ ready ? '编辑器已连接' : '编辑器未连接' }}</span><span>{{ deploymentState || notice }}</span></div>
    <div v-if="error" class="nr-error" role="alert"><span>{{ error.message }}<small v-if="error.code">{{ error.code }}<template v-if="error.requestId"> · {{ error.requestId }}</template></small></span><button class="btn btn-ghost" @click="error = null">关闭</button></div>
    <div v-if="pending" class="nr-progress" role="status">{{ task?.message || '正在准备操作' }}<small v-if="task">{{ task.phase }} · {{ task.taskId }}</small></div>
    <div class="nr-canvas">
      <iframe v-if="editor" ref="iframe" :src="editor.url" title="Node-RED流程编辑器" referrerpolicy="no-referrer" allow="clipboard-read; clipboard-write" />
      <div v-else class="nr-welcome">
        <div class="nr-emblem">◇</div><h2>从一条连线开始</h2><p>拖入节点、连接数据、部署流程，在 Debug 中查看运行结果。</p>
        <div class="nr-steps"><span>01 拖拽编排</span><span>02 配置节点</span><span>03 部署与调试</span></div>
        <button class="btn btn-primary" :disabled="pending || !status || statusUnknown || !status.supported || status.recoveryRequired" @click="command('prepare')">{{ status?.installed ? '打开工作台' : '初始化并打开工作台' }}</button>
        <p class="muted nr-hint">{{ status?.supported === false ? '首版运行环境支持 Windows x64。' : '独立引擎 · 项目内保存 · 无需另装 Node.js' }}</p>
        <button v-if="statusUnknown" class="btn btn-secondary" @click="load">重新读取状态</button>
      </div>
      <div v-if="editor && !ready" class="nr-disconnected"><span>编辑器未连接，部署已暂停</span><button class="btn btn-secondary" :disabled="pending || status?.engine !== 'RUNNING'" @click="connect">重新连接</button><button class="btn btn-ghost" @click="settings = true">引擎设置</button></div>
    </div>
    <footer class="nr-footnote">部署会执行流程；成功表示引擎已接受部署，设备连接情况请查看节点状态与 Debug。普通 JSON 导出不包含完整凭据备份。</footer>

    <div v-if="settings" class="nr-settings-backdrop" @click.self="settings = false">
      <aside class="nr-settings" role="dialog" aria-modal="true" aria-label="引擎设置">
        <header><h2>引擎设置</h2><button class="btn btn-ghost" @click="settings = false">关闭</button></header>
        <section><h3>运行状态</h3><p>{{ engineLabel }}</p><dl><dt>Node-RED</dt><dd>{{ status?.installation?.release?.nodeRedVersion || '尚未安装' }}</dd><dt>Node.js</dt><dd>{{ status?.installation?.release?.nodeVersion || '—' }}</dd><dt>本机端口</dt><dd>{{ status?.port || '自动分配' }}</dd></dl>
          <div class="button-row"><button class="btn btn-primary" :disabled="pending || !stopped" @click="command('prepare')">启动引擎</button><button class="btn btn-secondary" :disabled="pending || stopped || !status" @click="command('stop')">停止全部流程与引擎</button><button class="btn btn-secondary" :disabled="pending || status?.engine !== 'RUNNING'" @click="connect">重新连接编辑器</button><button class="btn btn-ghost" @click="load">刷新状态</button></div>
        </section>
        <section><h3>环境维护</h3><p class="muted">使用本项目独立构建组件；更新后保持停止。移除环境保留流程和凭据。</p>
          <div class="button-row"><button class="btn btn-secondary" :disabled="pending" @click="checkUpdate">检查更新</button><button class="btn btn-secondary" :disabled="pending || !stopped || !update?.available" @click="command('update')">更新环境</button><button class="btn nr-danger" :disabled="pending || !stopped || !status?.installed" @click="command('remove-environment')">移除环境</button></div>
          <p v-if="update">{{ update.available ? 'npm 官方源有更新版本' : '当前已是 npm 官方源最新版' }} · {{ update.release.buildId }}</p>
        </section>
        <section><h3>数据与快照</h3><p class="nr-path">{{ status?.dataDirectory }}</p><button class="btn btn-secondary" :disabled="pending" @click="command('open-directory')">打开数据目录</button><p class="muted">完整快照目录</p><p class="nr-path">{{ status?.snapshotDirectory }}</p></section>
        <section><h3>高级设置</h3><label class="field"><span>下次启动端口（留空自动分配）</span><input v-model="port" class="input" type="number" min="1024" max="65535" :disabled="!stopped" placeholder="自动分配"></label><p class="muted">HTTP In 仅回环访问，调用时需单独携带 X-ToolHelper-Flow-Key。</p><button class="btn btn-secondary" @click="httpKey ? httpKey = '' : showHttpKey()">{{ httpKey ? '隐藏调用密钥' : '显示 HTTP In 调用密钥' }}</button><input v-if="httpKey" class="input nr-secret" readonly :value="httpKey" aria-label="HTTP In调用密钥"></section>
        <section><header><h3>管理日志</h3><div class="button-row"><button class="btn btn-ghost" @click="loadLogs">刷新</button><button class="btn btn-ghost" @click="logs = []">清空显示</button></div></header><pre class="nr-logs">{{ logs.join('\n') || '暂无管理日志；不收集流程Debug中的业务数据。' }}</pre></section>
      </aside>
    </div>
  </section>
</template>

<style scoped>
.nr-workbench{display:flex;flex-direction:column;min-height:650px;height:calc(100dvh - 210px);border:1px solid var(--border);border-radius:10px;overflow:hidden;background:var(--surface)}
.nr-toolbar,.nr-workspace,.nr-status,.nr-settings header{display:flex;align-items:center;justify-content:space-between;gap:12px}.nr-toolbar{padding:14px 16px;flex-wrap:wrap;border-bottom:1px solid var(--border)}.nr-workspace{justify-content:flex-start;min-width:180px}.nr-workspace strong{max-width:250px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.nr-mark{color:var(--accent);font-size:10px;font-weight:800;letter-spacing:2px}.nr-deploy-type{width:130px;min-height:42px}.nr-status{padding:8px 16px;background:var(--bg);font-size:12px;color:var(--muted);flex-wrap:wrap}.nr-live{color:var(--success)}.nr-canvas{position:relative;flex:1;min-height:0}.nr-canvas iframe{width:100%;height:100%;border:0;display:block;background:white}.nr-welcome{height:100%;display:flex;align-items:center;justify-content:center;flex-direction:column;text-align:center;padding:28px;background:radial-gradient(ellipse at top,var(--surface-warm),var(--surface) 65%)}.nr-emblem{font-size:60px;color:var(--accent);line-height:1}.nr-welcome h2{font-size:26px;margin:18px 0 6px}.nr-welcome p{color:var(--muted);line-height:1.8}.nr-steps{display:flex;gap:28px;margin:20px 0 28px;font-size:12px;color:var(--muted)}.nr-hint{font-size:11px}.nr-footnote{font-size:11px;color:var(--muted);padding:9px 14px;border-top:1px solid var(--border)}.nr-error,.nr-progress{display:flex;gap:12px;align-items:center;justify-content:space-between;padding:10px 16px;background:var(--surface-warm);color:var(--danger);font-size:13px}.nr-error small,.nr-progress small{display:block;margin-top:4px;font-size:10px;word-break:break-all}.nr-progress{color:var(--fg)}.nr-disconnected{position:absolute;inset:0 0 auto;display:flex;gap:12px;align-items:center;justify-content:center;padding:12px;background:var(--surface-warm);box-shadow:0 2px 8px #0001;font-size:12px}.nr-settings-backdrop{position:fixed;inset:0;background:#14213b55;z-index:55;display:flex;justify-content:flex-end}.nr-settings{width:min(600px,100%);height:100%;overflow:auto;background:var(--surface);padding:20px 24px;box-shadow:-10px 0 35px #0002}.nr-settings>header{position:sticky;top:-20px;background:var(--surface);z-index:1;border-bottom:1px solid var(--border)}.nr-settings h2{font-size:20px}.nr-settings h3{font-size:14px;margin:0 0 12px}.nr-settings section{padding:22px 0;border-bottom:1px solid var(--border)}.nr-settings p{font-size:12px;line-height:1.7}.nr-settings dl{display:grid;grid-template-columns:110px 1fr;font-size:12px;gap:9px}.nr-settings dt{color:var(--muted)}.nr-settings dd{margin:0}.nr-path{word-break:break-all;font-family:var(--font-mono)}.nr-danger{border-color:var(--danger);color:var(--danger)}.nr-logs{max-height:200px;overflow:auto;white-space:pre-wrap;word-break:break-all;background:var(--bg);padding:12px;font-size:11px}.nr-secret{margin-top:12px;font-family:var(--font-mono)}
@media(max-width:900px){.nr-workbench{height:calc(100dvh - 200px);min-height:600px}.nr-toolbar{padding:10px}.nr-toolbar .button-row{gap:5px}.nr-toolbar .btn{padding:6px 9px}.nr-steps{gap:12px}.nr-disconnected{flex-wrap:wrap}}
</style>
