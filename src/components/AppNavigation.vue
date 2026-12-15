<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useNavigation } from '@/stores/navigation'
import AppSidebar from './AppSidebar.vue'
import Icon from './WorkbenchIcon.vue'
import ToolDialog from './ToolDialog.vue'

const route = useRoute()
const router = useRouter()
const navigation = useNavigation()
const mode = ref('')
const compact = ref(false)
const drawer = ref(false)
const mobile = window.matchMedia('(max-width: 820px)')
const narrow = ref(mobile.matches)
const menuButton = ref(null)
const tabs = ref(null)
const active = computed(() => route.meta.tool)
const pinned = computed(() => navigation.favorites.includes(route.name))

function closeMenu() {
  if (!drawer.value) return
  drawer.value = false
  nextTick(() => menuButton.value?.focus())
}

function toggleMenu() {
  if (!narrow.value) compact.value = !compact.value
  else if (drawer.value) closeMenu()
  else drawer.value = true
}

function shortcut(event) {
  if (event.isComposing || event.defaultPrevented) return
  const key = event.key.toLowerCase()
  if (key === 'escape' && drawer.value) return closeMenu()
  if (!(event.ctrlKey || event.metaKey) || !['b', 'k'].includes(key)) return
  if (document.querySelector('dialog[open], [aria-modal="true"]')) return
  event.preventDefault()
  if (key === 'b') return toggleMenu()
  closeMenu()
  mode.value = 'search'
}

function revealTab() {
  tabs.value?.querySelector('.active')?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
}

function resize() {
  narrow.value = mobile.matches
  if (!narrow.value) drawer.value = false
  nextTick(revealTab)
}

function closeTab(id) {
  return navigation.closeTab(id, route.name, name => router.replace({ name }))
}

watch(() => route.name, name => {
  closeMenu()
  mode.value = ''
  navigation.visit(name)
}, { immediate: true })

watch([() => route.name, compact, () => navigation.tabs.length], revealTab, { flush: 'post' })
onMounted(() => {
  revealTab()
  document.addEventListener('keydown', shortcut)
  window.addEventListener('resize', resize)
})
onUnmounted(() => {
  document.removeEventListener('keydown', shortcut)
  window.removeEventListener('resize', resize)
})
</script>

<template>
  <div class="shell" :class="{ compact }">
    <div v-if="drawer" class="shade" aria-hidden="true" @click="closeMenu"></div>
    <AppSidebar :compact="compact" :drawer="drawer" @close="closeMenu" />
    <div class="body" :inert="drawer">
      <header class="bar nav-surface">
        <button ref="menuButton" class="icon-btn" title="切换菜单 (Ctrl+B)" aria-label="切换菜单"
          aria-controls="tool-directory" :aria-expanded="narrow ? drawer : !compact" @click="toggleMenu">
          <Icon class="desktop" :name="compact ? 'panelOpen' : 'panelClose'" :size="20" />
          <Icon class="mobile" name="menu" :size="21" />
        </button>
        <nav ref="tabs" aria-label="已打开的工具" class="tabs">
          <div v-for="tab in navigation.tabs" :key="tab.id" class="tab" :class="{ active: route.name === tab.id }">
            <RouterLink :to="{ name: tab.id }"><Icon :name="tab.icon" :size="17" /><span>{{ tab.name }}</span></RouterLink>
            <button v-if="tab.id !== 'home'" class="close" :aria-label="'关闭' + tab.name" @click="closeTab(tab.id)">
              <Icon name="close" :size="14" />
            </button>
          </div>
        </nav>
        <div class="actions">
          <button v-if="active?.group" class="icon-btn pin" :aria-pressed="pinned" :aria-label="pinned ? '移出常用' : '加入常用'"
            :title="pinned ? '移出常用' : '加入常用'" @click="navigation.toggleFavorite(active.id)">
            <Icon name="star" :filled="pinned" />
          </button>
          <button class="icon-btn" title="快速查找 (Ctrl+K)" aria-label="快速查找" @click="mode = 'search'"><Icon name="search" :size="20" /></button>
          <button class="icon-btn desktop" title="键盘快捷键" aria-label="键盘快捷键" @click="mode = 'keys'"><Icon name="keyboard" :size="21" /></button>
        </div>
      </header>
      <slot />
    </div>
    <ToolDialog v-if="mode" :mode="mode" @close="mode = ''" />
  </div>
</template>

<style scoped src="@/assets/styles/navigation.css"></style>
<style scoped>
.mobile { display:none }
.shell { display:grid; grid-template-columns:var(--side) minmax(0,1fr); height:100vh; height:100dvh; overflow:hidden }
.shell { --side:244px; --bar:62px; grid-template-rows:minmax(0,1fr) }
@media(min-width:821px) and (max-height:875px) {
  .shell { --bar:56px }
}
@media(min-width:821px) {
  .compact { --side:68px }
}
/* 顶部标签在空间不足时横向滚动，查找与侧栏开关始终可用。 */
.body { display:grid; grid-template-columns:minmax(0,1fr); grid-template-rows:var(--bar) minmax(0,1fr); min-height:0; min-width:0 }
.bar { display:flex; align-items:center; padding:0 22px 0 16px; background:white; border-bottom:1px solid var(--line); gap:15px }
.tabs,.actions,.tab { display:flex; align-items:center }
.tabs { overflow:auto hidden; scrollbar-width:none; height:100%; flex:1; gap:4px }
.tab { height:100%; flex:none; position:relative; gap:2px; padding:0 8px; color:#57697e }
.tab:first-child { padding-inline:13px }
.tab>a { height:100%; white-space:nowrap; padding-inline:4px }
.tab.active { font-weight:600; color:var(--accent) }
.tab.active:after { content:""; position:absolute; bottom:0; height:3px; background:#0ba38e; left:5px; right:5px; border-radius:3px 3px 0 0 }
.tab:hover { color:var(--accent); background:#f5faf9 }
.close { width:22px; height:22px; color:#8192a0; border-radius:5px }
.close:hover { background:#e3ecee; color:#273c4e }
.actions { gap:6px; padding-left:16px; border-left:1px solid var(--line) }
.pin[aria-pressed=true] { color:#eea824 }
@media(max-width:820px) {
  .shell { --bar:54px }
  .desktop { display:none }
  .mobile { display:block }
  .shell { grid-template-columns:minmax(0,1fr) }
  .shade { position:fixed; inset:0; z-index:60; background:#162f4559; backdrop-filter:blur(3px) }
  .bar { padding:0 10px; gap:7px }
  .actions { padding-left:6px }
  .tab { padding:0 3px }
  .tab:first-child { padding-inline:7px }
  .close { width:28px; height:30px }
}
@media(max-width:480px) {
  .actions { gap:0; padding-left:2px }
  .tab a { max-width:calc(100vw - 188px); min-width:0 }
  .tab a span { overflow:hidden; text-overflow:ellipsis }
}
</style>
