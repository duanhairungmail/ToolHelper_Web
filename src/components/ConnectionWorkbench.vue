<script setup>
import { computed, nextTick, onUnmounted, reactive, ref, watch } from 'vue'
import { useLogDrawer } from '@/composables/useLogDrawer'
import { useAppStore } from '@/stores/app'
import Icon from './ConnectionIcon.vue'
import PluginArt from './PluginArt.vue'
import DatabaseArt from './DatabaseArt.vue'

const props = defineProps({
  client: { type: String, required: true },
  title: { type: String, required: true },
  db: Boolean,
  usePlugin: { type: Function, required: true },
  useConnection: { type: Function, required: true }
})
const protocols = {
  SSH: { port: 22, label: '远程终端', icon: 'terminal' },
  SFTP: { port: 22, label: '文件传输', icon: 'folder' },
  RDP: { port: 3389, label: '远程桌面', icon: 'monitor' },
  VNC: { port: 5900, label: '屏幕共享', icon: 'cast' },
  MySQL: { port: 3306, icon: 'db' },
  PostgreSQL: { port: 5432, icon: 'layers' }
}
const types = props.db ? ['MySQL', 'PostgreSQL'] : ['SSH', 'SFTP', 'RDP', 'VNC']
const store = useAppStore()
const { lines, append, clear } = useLogDrawer()
const expanded = ref(false)
const logs = computed(() => (expanded.value ? [...lines.value].reverse() : lines.value.slice(-1)))
const { snapshot, available, checking, task, error, busy, installed, usable, badge, refresh, perform } =
  props.usePlugin({ append, setStatus: store.setStatus.bind(store) })
const form = reactive(props.useConnection(perform))
const selected = ref('')
const hostInput = ref(null)
const running = computed(() => snapshot.value?.running?.state === 'RUNNING')
const missing = computed(() => snapshot.value?.state === 'NOT_INSTALLED')
const canConnect = computed(() => usable.value && installed.value)
const activeTask = computed(() => task.value && !['SUCCEEDED', 'FAILED', 'INTERRUPTED'].includes(task.value.status) ? task.value : null)
const progress = computed(() => activeTask.value?.totalBytes
  ? Math.min(100, Math.floor(activeTask.value.downloadedBytes / activeTask.value.totalBytes * 100)) : null)
const issue = computed(() => {
  if (!available.value) return ''
  if (!snapshot.value.platformSupported) return '请在 Windows x64 登录用户的桌面中运行本机服务。'
  if (['BROKEN', 'RECOVERY_REQUIRED'].includes(snapshot.value.state)) return snapshot.value.message + '。可打开管理目录核对。'
  return ''
})

function clearPassword() {
  if (props.db) form.clearPassword()
}
watch(canConnect, ready => { if (!ready) clearPassword() })
onUnmounted(clearPassword)

// 收起时保留普通字段。重新选择时使用协议默认端口，避免沿用上一目标的自定义端口。
async function select(type) {
  clearPassword()
  form.formError = ''
  selected.value = selected.value === type ? '' : type
  if (!selected.value) return
  if (props.db) form.type = type.toUpperCase()
  else form.protocol = type
  form.port = protocols[type].port
  await nextTick()
  if (window.matchMedia('(pointer:fine)').matches) hostInput.value?.focus({ preventScroll: true })
}
function reset() {
  clearPassword()
  Object.assign(form, { host: '', port: protocols[selected.value].port, username: '', formError: '' })
  if (props.db) Object.assign(form, { database: '', connectionName: '', ssl: false })
  hostInput.value.focus()
}
function connect() {
  if (selected.value && canConnect.value) form.connect()
}
</script>

<template>
  <div class="connection-workbench">
    <div class="line heading">
      <h1>{{ title }}</h1>
      <span class="service line" :class="{ offline: !available, pending: checking }" role="status">
        <i></i>{{ checking ? '正在连接本机服务' : available ? '本机服务可用' : '本机服务离线' }}
      </span>
    </div>
    <div v-if="issue" class="error status-message" role="alert">{{ issue }}</div>
    <div v-if="error" class="error status-message" role="alert">
      {{ error.message }}<small>{{ error.code }}<template v-if="error.requestId"> · 请求标识 {{ error.requestId }}</template></small>
    </div>
    <div class="connection-grid">
      <form class="sheet connect" :class="{ choosing: !selected }" autocomplete="off" @submit.prevent="connect" @input="form.formError = ''">
        <div class="line section-head">
          <h2><Icon :name="db ? 'database' : 'network'" :size="19"/>{{ db ? '选择数据库类型' : '选择连接协议' }}</h2>
          <button v-if="selected" type="button" class="quiet" @click="select(selected)">收起参数<Icon name="down" class="up" :size="15"/></button>
        </div>
        <div class="form-body">
          <div class="types" :class="{ twin: db }" role="group" :aria-label="db ? '数据库类型' : '协议'">
            <button type="button" v-for="type in types" :key="type" :class="type" :aria-pressed="selected===type"
              :aria-expanded="selected===type" :aria-controls="selected ? 'connection-fields' : undefined" @click="select(type)">
              <DatabaseArt v-if="!selected && db" :type="type"/>
              <span class="glyph"><Icon :name="protocols[type].icon" :size="selected ? 21 : 27"/></span>
              <span><b>{{ type }}</b><small>{{ db ? '默认端口 ' + protocols[type].port : protocols[type].label }}</small></span>
              <template v-if="!selected">
                <span class="line enter"><span v-if="!db">默认端口 {{ protocols[type].port }}</span><span v-else>填写参数</span><Icon name="arrow" :size="17"/></span>
              </template>
              <i v-if="selected===type"><Icon name="check" :size="12"/></i>
            </button>
          </div>
          <div id="connection-fields" v-if="selected" :key="selected">
            <div class="line section-head"><h2>{{ selected }} 连接参数</h2>
              <button type="button" class="quiet" @click="reset"><Icon name="reset" :size="15"/>重置</button>
            </div>
            <div class="address">
              <label>{{ db ? '主机地址' : 'IP 地址' }}
                <span class="entry"><Icon name="server"/><input ref="hostInput" v-model="form.host" :maxlength="db ? 253 : 45"
                  :placeholder="db ? '输入 IP 地址或主机名' : '输入 IPv4 或 IPv6 地址'" spellcheck="false" required></span>
              </label>
              <label>端口<span class="entry"><Icon name="port"/><input type="number" v-model.number="form.port" min="1" max="65535" step="1" required></span></label>
            </div>
            <div :class="{ pair: db }">
              <label>用户名<small v-if="selected==='VNC'">可选</small>
                <span class="entry"><Icon name="user"/><input v-model="form.username" maxlength="256"
                  :placeholder="selected==='RDP' ? '输入用户名或域用户名' : '输入用户名'" :required="selected!=='VNC'"></span>
              </label>
              <label v-if="db">数据库名<small>可选</small>
                <span class="entry"><Icon name="database"/><input maxlength="256" v-model="form.database" placeholder="留空使用默认数据库"></span>
              </label>
            </div>
            <template v-if="db">
              <label>连接名<small>可选</small><span class="entry"><Icon name="tag"/><input v-model="form.connectionName" maxlength="256" placeholder="本次连接的显示名称"></span></label>
              <div class="line switches">
                <label><input type="checkbox" v-model="form.ssl"><i></i>启用 TLS</label>
                <label><input type="checkbox" :disabled="!canConnect" v-model="form.transferPassword"><i></i>本次传递密码</label>
              </div>
              <div v-if="form.transferPassword">
                <label>密码<small>可为空</small><span class="entry"><Icon name="lock"/><input v-model="form.password" type="password" autocomplete="new-password" placeholder="请输入本次连接的密码" maxlength="2048"></span></label>
                <p class="warning">密码会进入 DBX 进程命令行，本机有权限的程序可能读取。</p>
              </div>
            </template>
            <div v-if="form.formError" class="error" role="alert">{{ form.formError }}</div>
          </div>
        </div>
        <div class="form-foot" v-if="selected">
          <div class="line hint"><Icon name="shield"/>
            <span v-if="checking">正在获取插件状态…</span>
            <span v-else-if="!available">本机服务离线，请刷新插件状态。</span>
            <span v-else-if="issue">{{ badge }}，请查看页面提示。</span>
            <span v-else-if="missing">可先填写参数，下载 {{ client }} 后即可连接。</span>
            <span v-else-if="!db">密码、密钥和首次信任确认将在 electerm 中完成。</span>
            <span v-else>{{ form.transferPassword ? '提交后自动清空密码，不自动重试。' : '默认不传密码，可在 DBX 中完成认证。' }}</span>
          </div>
          <button v-if="!available" type="button" class="primary" :disabled="checking" @click="refresh">刷新状态</button>
          <button v-else-if="missing" type="button" class="primary" :disabled="!usable" @click="perform('install')"><Icon name="export"/>下载插件</button>
          <button v-else type="submit" class="primary" :disabled="!canConnect">外挂连接<Icon name="arrow" :size="19"/></button>
        </div>
      </form>

      <aside class="sheet plugin">
        <div class="banner">
          <PluginArt :database="db"/>
          <strong>{{ client }}</strong>
          <span>{{ db ? '数据库客户端' : '远程连接客户端' }}</span>
          <small>Windows x64</small>
        </div>
        <div class="plugin-body">
          <div class="line section-head">
            <h2>插件管理</h2>
            <button class="quiet" :disabled="checking" @click="refresh"><Icon name="refresh" :size="15"/>刷新状态</button>
          </div>
          <dl>
            <div><dt>插件状态</dt><dd :class="{ good: available && installed }"><Icon :name="available && installed ? 'ok' : 'http'" :size="15"/>{{ badge }}</dd></div>
            <div v-if="available && installed"><dt>进程状态</dt><dd>{{ running ? '运行中' : snapshot.running?.state === 'NOT_OBSERVED' ? '未检测到运行' : '无法确认' }}</dd></div>
            <div><dt>发行版本</dt><dd>{{ available && snapshot.version || '—' }}</dd></div>
            <div v-if="db"><dt>包内版本</dt><dd>{{ available && snapshot.packageVersion || '—' }}</dd></div>
          </dl>
          <details v-if="available && snapshot.directory" class="paths">
            <summary>目录信息</summary><code>{{ snapshot.directory }}</code>
            <template v-if="db && installed && snapshot.userDataDirectory"><span>用户数据</span><code>{{ snapshot.userDataDirectory }}</code></template>
          </details>
          <div v-if="available && busy" class="progress" role="status">
            <template v-if="activeTask">
              {{ activeTask.message }} · {{ activeTask.phase }}
              <template v-if="progress !== null">{{ progress }}%<progress :value="progress" max="100" aria-label="下载进度"/></template>
              <small>任务 {{ activeTask.taskId }}</small>
            </template>
            <template v-else>{{ snapshot.activePluginId || client }} 正在处理请求…</template>
          </div>
          <p v-if="available && running" class="running">更新或删除前请先退出 {{ client }}。</p>
          <div class="management">
            <button class="launch" :disabled="!usable || !installed || running" @click="perform('launch')"><Icon name="play" :size="14"/>{{ available && running ? '外挂运行中' : '启动外挂' }}</button>
            <button :disabled="!usable || !missing" @click="perform('install')"><Icon name="export"/>下载插件</button>
            <button :disabled="!usable || !installed || running" @click="perform('update')"><Icon name="upload"/>插件更新</button>
            <button :disabled="!usable" @click="perform('open-directory')"><Icon name="folder"/>打开所在目录</button>
            <button class="danger" :disabled="!usable || !installed || running" @click="perform('uninstall')"><Icon name="clear"/>删除插件</button>
          </div>
        </div>
      </aside>
    </div>

    <section class="sheet logs">
      <div class="line section-head">
        <h2><Icon name="terminal" :size="19"/>运行日志</h2>
        <button class="quiet" :disabled="!lines.length" @click="clear"><Icon name="clear" :size="15"/>清空</button>
        <button class="quiet" :aria-expanded="expanded" @click="expanded = !expanded">{{ expanded ? '收起' : '展开' }}<Icon name="down" :size="15"/></button>
      </div>
      <ul aria-live="polite">
        <li v-for="(entry,n) in logs" :key="n" class="line">
          <time>{{ entry.slice(1,9) }}</time><Icon name="http" :size="15"/>{{ entry.slice(11) }}
        </li>
        <li v-if="!logs.length">暂无运行日志</li>
      </ul>
    </section>
  </div>
</template>

<style scoped src="../assets/styles/connections.css"></style>
