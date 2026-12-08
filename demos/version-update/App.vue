<script setup>
import { computed, nextTick, onBeforeUnmount, ref } from 'vue'
import Icon from '../../src/components/NavigationIcon.vue'
import logo from '../../src/assets/logo.png'
import version from '../../VERSION?raw'

const installedVersion = version.trim()
const [major, minor] = installedVersion.split('.')
const demoRelease = {
  version: `${major}.${Number(minor) + 1}.0`,
  platform: 'Windows x64',
  notes: [
    { label: '新增', text: '新增版本更新页面，可查看当前版本和更新说明。' },
    { label: '优化', text: '优化工具目录在窄窗口下的展开与收起。' },
    { label: '修复', text: '修复切换工具时状态提示未及时刷新的问题。' }
  ]
}

const scenario = ref('available')
const currentVersion = ref(installedVersion)
const state = ref('available')
const checkedAt = ref('')
const heading = ref(null)
let timer

const feedback = {
  available: ['发现新版本', '查看更新说明后，可以体验安装流程。'],
  checking: ['正在检查更新', '正在读取本次演示的版本信息。'],
  current: ['已是最新版本', '当前演示场景没有可安装的更新。'],
  failed: ['检查更新失败', '模拟更新服务暂不可用，可以重新检查。'],
  downloading: ['正在模拟下载', '安装包下载进度仅供演示。'],
  installing: ['正在模拟安装', '完成后，页面上的当前版本号会更新。'],
  complete: ['模拟更新完成', '已切换到演示版本。']
}
const busy = computed(() => ['checking', 'downloading', 'installing'].includes(state.value))
const hasRelease = computed(() => ['available', 'downloading', 'installing', 'complete'].includes(state.value))

function resetScenario() {
  currentVersion.value = installedVersion
  checkedAt.value = ''
  state.value = 'ready'
}

function checkForUpdates() {
  if (busy.value) return
  state.value = 'checking'
  timer = setTimeout(() => {
    checkedAt.value = new Intl.DateTimeFormat('zh-CN', {
      hour: '2-digit', minute: '2-digit', second: '2-digit'
    }).format(new Date())
    state.value = scenario.value === 'available' && currentVersion.value === demoRelease.version
      ? 'current'
      : scenario.value
  }, 650)
}

function installUpdate() {
  if (state.value !== 'available') return
  state.value = 'downloading'
  // 模拟下载与安装的状态切换，只有安装完成才更新当前版本号。
  timer = setTimeout(() => {
    state.value = 'installing'
    timer = setTimeout(() => {
      currentVersion.value = demoRelease.version
      state.value = 'complete'
    }, 900)
  }, 1000)
}

async function goToUpdate() {
  await nextTick()
  heading.value?.focus()
}

onBeforeUnmount(() => clearTimeout(timer))
</script>

<template>
  <div class="update-demo">
    <aside class="demo-sidebar">
      <div class="demo-brand">
        <img :src="logo" alt="" width="36" height="36" />
        <div><strong>ToolHelper</strong><span>调试与运维工作台</span></div>
      </div>
      <nav aria-label="版本管理" class="demo-nav">
        <span class="nav-caption">系统</span>
        <a href="#version-update" aria-current="page" @click="goToUpdate">
          <Icon name="clock" :size="18" />版本更新
        </a>
        <a href="#release-notes"><Icon name="code" :size="18" />更新说明</a>
      </nav>
      <a class="version-entry" href="#version-update" @click="goToUpdate">
        <span class="entry-icon"><Icon name="monitor" :size="18" /></span>
        <span class="entry-copy"><span>当前版本</span><strong>v{{ currentVersion }}</strong></span>
        <Icon name="chevron" :size="15" />
      </a>
    </aside>

    <main id="version-update" class="demo-main">
      <div class="demo-toolbar">
        <span class="breadcrumb">系统 <Icon name="chevron" :size="13" /> <strong>版本更新</strong></span>
        <label class="scenario-control">
          演示场景
          <select v-model="scenario" :disabled="busy" @change="resetScenario">
            <option value="available">发现新版本</option>
            <option value="current">已是最新版本</option>
            <option value="failed">检查失败</option>
          </select>
        </label>
      </div>

      <div class="demo-content">
        <header class="demo-heading">
          <h1 ref="heading" tabindex="-1">版本更新</h1>
          <p>查看 ToolHelper 的当前版本、可用更新和更新说明。</p>
        </header>

        <div class="version-grid">
          <section class="demo-card installed-card" aria-labelledby="installed-heading">
            <span class="card-icon installed-icon"><Icon name="monitor" :size="22" /></span>
            <h2 id="installed-heading">当前版本</h2>
            <p class="version-number">v{{ currentVersion }}</p>
            <p class="version-platform">{{ demoRelease.platform }}</p>
          </section>

          <section class="demo-card update-card" aria-labelledby="check-heading">
            <div class="check-header">
              <span class="card-icon"><Icon name="clock" :size="22" /></span>
              <div><h2 id="check-heading">检查更新</h2><p>{{ checkedAt ? `最近检查 ${checkedAt}` : '手动检查可用版本' }}</p></div>
              <button class="demo-button secondary" type="button" :disabled="busy" @click="checkForUpdates">
                {{ state === 'checking' ? '正在检查…' : state === 'failed' ? '重新检查' : '检查更新' }}
              </button>
            </div>

            <div v-if="state === 'ready'" class="update-status status-neutral" role="status">点击「检查更新」查看所选场景。</div>
            <div v-else class="update-status" :class="`status-${state}`" role="status">
              <div class="status-title"><span class="status-dot" aria-hidden="true"></span>{{ feedback[state][0] }}</div>
              <strong v-if="hasRelease" class="release-version">v{{ demoRelease.version }}</strong>
              <p>{{ feedback[state][1] }}</p>
              <progress v-if="state === 'downloading' || state === 'installing'" :aria-label="feedback[state][0]"></progress>
            </div>

            <div v-if="state === 'available'" class="update-action">
              <button class="demo-button primary" type="button" @click="installUpdate">模拟安装更新 <Icon name="chevron" :size="15" /></button>
            </div>
          </section>
        </div>

        <section id="release-notes" class="demo-card notes-card" aria-labelledby="notes-heading">
          <div class="notes-header">
            <span class="card-icon installed-icon"><Icon name="code" :size="22" /></span>
            <div><h2 id="notes-heading">更新说明</h2><p>v{{ demoRelease.version }} · 演示版本</p></div>
          </div>
          <ul>
            <li v-for="note in demoRelease.notes" :key="note.label">
              <span class="note-label">{{ note.label }}</span><span>{{ note.text }}</span>
            </li>
          </ul>
        </section>
        <footer class="demo-footer">前端演示 · 检查、下载和安装均为模拟操作</footer>
      </div>
    </main>
  </div>
</template>
