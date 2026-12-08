<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useAppStore } from '@/stores/app'
import { tools, toolGroups } from '@/config/tools'
import Icon from './NavigationIcon.vue'
import logo from '@/assets/logo.png'

const route = useRoute(), store = useAppStore()
const category = ref(''), collapsedGroups = ref([])
const expanded = computed(() => store.sidebarExpanded || store.sidebarOpen)
const categories = [
  { name: '连接与接口', icon: 'link', caption: '连接' },
  { name: 'MQTT 测试工具', icon: 'flow', caption: 'MQTT' },
  { name: '安全与运维', icon: 'shield', caption: '运维' },
  { name: '调试工具', icon: 'terminal', caption: '调试' }
]
const icons = { remote: 'monitor', database: 'database', api: 'code', mac: 'network', nodered: 'flow',
  'early-modbus-mqtt': 'server', 'meter-io-mqtt': 'sliders', druid: 'scan', kylin: 'shield', serial: 'plug',
  modbus: 'server', ping: 'network', cron: 'clock', sql: 'database', aes: 'lock' }
const activeTool = computed(() => tools.find(tool => tool.id === route.name))
const matching = computed(() => tools.filter(tool => !category.value || tool.group === category.value))
const groups = computed(() => toolGroups.filter(group => matching.value.some(tool => tool.group === group)))
function chooseCategory(name) {
  category.value = name; store.sidebarExpanded = true
  collapsedGroups.value = collapsedGroups.value.filter(group => group !== name)
}
function toggleGroup(group) {
  collapsedGroups.value = collapsedGroups.value.includes(group) ? collapsedGroups.value.filter(item => item !== group) : [...collapsedGroups.value, group]
}
// 外部路由跳转也要显露当前入口，避免选中项被上一个分类或折叠组隐藏。
watch(() => route.name, () => {
  const group = activeTool.value?.group
  if (group) {
    if (category.value && category.value !== group) category.value = group
    collapsedGroups.value = collapsedGroups.value.filter(item => item !== group)
  }
  store.sidebarOpen = false
})
function toggleDirectory() {
  if (store.sidebarOpen) store.sidebarOpen = false
  else store.sidebarExpanded = !store.sidebarExpanded
}
</script>

<template>
  <button v-if="store.sidebarOpen" class="navigation-backdrop" aria-label="关闭工具菜单" @click="store.sidebarOpen = false"></button>
  <aside class="navigation-shell" :class="{ 'is-collapsed': !expanded, 'mobile-open': store.sidebarOpen }" aria-label="ToolHelper 工具菜单" data-od-id="tool-sidebar" @keydown.esc="store.sidebarOpen = false">
    <div class="navigation-rail">
      <button class="navigation-logo" aria-label="展开全部工具" title="ToolHelper · 全部工具" @click="chooseCategory('')"><img :src="logo" alt="ToolHelper 标志" /></button>
      <div class="rail-separator"></div>
      <nav class="category-rail" aria-label="工具分类">
        <button class="category-button" :class="{ selected: !category }" :aria-pressed="!category" data-tip="全部工具" @click="chooseCategory('')"><Icon name="grid" :size="21" /><span>全部</span></button>
        <button v-for="item in categories" :key="item.name" class="category-button" :class="{ selected: category === item.name, 'contains-current': activeTool?.group === item.name }" :aria-pressed="category === item.name" :aria-label="item.name" :data-tip="item.name" @click="chooseCategory(item.name)"><Icon :name="item.icon" :size="21" /><span>{{ item.caption }}</span><i v-if="activeTool?.group === item.name" class="category-current"></i></button>
        <RouterLink
          :to="{ name: 'version-update' }"
          class="category-button version-rail-link"

          title="关于"
          @click="store.sidebarOpen = false"
        >
          <Icon name="monitor" :size="21" />
          <span>关于</span>
        </RouterLink>
      </nav>
      <div class="navigation-rail-bottom">
        <button class="rail-toggle" :aria-label="expanded ? '收起工具目录' : '展开工具目录'" :title="expanded ? '收起工具目录' : '展开工具目录'" :aria-expanded="expanded" @click="toggleDirectory"><Icon :name="expanded ? 'panelClose' : 'panelOpen'" :size="20" /></button>
        <span class="rail-monogram">TH</span>
      </div>
    </div>

    <div v-if="expanded" class="tool-directory">
      <header class="directory-brand"><div><strong>ToolHelper</strong><p>调试与运维工作台</p></div><button class="directory-close" aria-label="关闭工具目录" @click="store.sidebarOpen = false"><Icon name="close" :size="17" /></button></header>
      <div class="directory-caption"><span>{{ category || '全部工具' }}</span><span>{{ matching.length }} 个工具</span></div>
      <nav class="directory-scroll" aria-label="工具目录">
        <section v-for="group in groups" :key="group" class="directory-group">
          <button class="directory-group-heading" :aria-expanded="!collapsedGroups.includes(group)" @click="toggleGroup(group)"><span>{{ group }}</span><span class="group-ending">{{ matching.filter(tool => tool.group === group).length }}<Icon name="down" :size="12" :class="{ rotated: collapsedGroups.includes(group) }" /></span></button>
          <div v-if="!collapsedGroups.includes(group)" class="directory-items">
            <RouterLink
              v-for="tool in matching.filter(item => item.group === group)"
              :key="tool.id"
              class="directory-tool"
              :class="{ active: route.name === tool.id }"
              :aria-current="route.name === tool.id ? 'page' : undefined"
              :to="`/tools/${tool.id}`"
              @click="store.sidebarOpen = false"
            >
              <span class="tool-icon"><Icon :name="icons[tool.id]" :size="18" /></span>
              <span class="tool-name">{{ tool.name }}</span>
              <Icon v-if="route.name === tool.id" name="chevron" :size="13" class="tool-chevron" />
            </RouterLink>
          </div>
        </section>
      </nav>
      <footer class="directory-footer"><span class="local-mark"><i></i>本机工作台</span><span>{{ tools.length }} 个工具</span></footer>
    </div>
  </aside>
</template>

<style scoped>
.navigation-shell { --nav-accent:#5558d9; --nav-line:#eceef5; position:relative; width:100%; min-height:0; height:100%; display:flex; z-index:20; color:#646b80; background:#fff; border-right:1px solid var(--nav-line); }
.navigation-rail { width:70px; flex:none; display:flex; flex-direction:column; align-items:center; border-right:1px solid var(--nav-line); background:#fcfcff; padding:22px 0 16px; }
button { font:inherit; cursor:pointer; }
.navigation-logo { width:38px; height:38px; padding:0; border:0; border-radius:11px; background:transparent; display:grid; place-items:center; }
.navigation-logo img { display:block; width:100%; height:100%; object-fit:contain; }
.rail-separator { height:1px; width:26px; margin:23px 0 17px; background:var(--nav-line); }
.category-rail { display:flex; flex-direction:column; gap:10px; }
.category-button { position:relative; width:48px; min-height:57px; padding:9px 0 7px; border:1px solid transparent; border-radius:10px; background:transparent; color:#172033; display:flex; flex-direction:column; align-items:center; gap:6px; }
.category-button>span { font-size:9px; line-height:1; }
.version-rail-link { text-decoration:none; }
.category-button.version-rail-link:hover { background:transparent; }
.version-rail-link[aria-current="page"] { font-weight:600; }
.category-button:hover { background:#f0f0fa; color:var(--nav-accent); }
.category-button.selected, .category-button.selected:hover { background:transparent; color:var(--nav-accent); border-color:transparent; }
.category-button.selected:before { display:none; }
.category-current { position:absolute; right:6px; top:7px; width:4px; height:4px; border-radius:50%; background:var(--nav-accent); }
.navigation-rail-bottom { margin-top:auto; display:flex; flex-direction:column; align-items:center; gap:19px; padding-top:24px; }
.rail-toggle { border:0; background:transparent; color:#172033; width:38px; height:36px; border-radius:8px; display:grid; place-items:center; }
.rail-toggle:hover { background:#eeedfd; color:var(--nav-accent); }
.rail-monogram { width:29px; height:29px; display:grid; place-items:center; background:#efedf8; border:1px solid #e6e1f3; color:#172033; border-radius:9px; font-size:10px; letter-spacing:.5px; }
.tool-directory { min-width:0; flex:1; display:flex; flex-direction:column; }
.directory-brand { display:flex; justify-content:space-between; align-items:center; padding:24px 17px 22px; }
.directory-brand strong { font-size:17px; color:#2e3349; font-weight:650; letter-spacing:-.6px; display:flex; align-items:center; gap:5px; }
.directory-brand p { margin:5px 0 0; font-size:10px; color:#4b5563; }
.directory-close { display:none; border:0; background:transparent; color:#172033; padding:5px; }
.directory-caption { padding:4px 18px 8px; display:flex; align-items:center; justify-content:space-between; font-size:10px; color:#172033; }
.directory-caption>span:first-child { color:#172033; }
.directory-scroll { overflow-y:auto; overscroll-behavior:contain; flex:1; min-height:0; padding:0 10px 16px; scrollbar-width:thin; scrollbar-color:#4b5563 transparent; }
.directory-group+.directory-group { margin-top:13px; }
.directory-group-heading { display:flex; align-items:center; justify-content:space-between; width:100%; padding:12px 9px 8px; border:0; background:transparent; color:#172033; font-size:10px; }
.group-ending { display:flex; align-items:center; gap:8px; color:#4b5563; font-size:9px; }
.group-ending svg { transition:transform .16s; }
.group-ending svg.rotated { transform:rotate(-90deg); }
.directory-items { display:flex; flex-direction:column; gap:3px; }
.directory-tool { text-decoration:none; display:flex; align-items:center; gap:10px; min-height:40px; border:1px solid transparent; border-radius:7px; padding:8px 10px; width:100%; text-align:left; background:transparent; color:#172033; position:relative; }
.tool-icon { display:grid; place-items:center; color:#a2a9bd; flex:none; }
.tool-name { font-size:11px; line-height:1.6; }
.directory-tool:hover { color:#5458b6; background:#f7f7fc; }
.directory-tool.active { background:#f0effe; color:var(--nav-accent); border-color:#4b5563; }
.directory-tool.active .tool-icon { color:#6960cd; }
.directory-tool.active .tool-name { font-weight:600; }
.tool-chevron { margin-left:auto; color:#a49bd9; flex:none; }
.directory-footer { min-height:58px; display:flex; align-items:center; justify-content:space-between; border-top:1px solid var(--nav-line); padding:0 18px; font-size:9px; color:#172033; }
.local-mark { display:flex; align-items:center; gap:6px; color:#172033; }
.local-mark i { width:5px; height:5px; border-radius:50%; background:#73b5a2; }
.navigation-shell.is-collapsed { width:100%; }
.navigation-shell.is-collapsed .navigation-rail { border-right:0; }
.is-collapsed .category-button:hover:after { content:attr(data-tip); position:absolute; left:56px; top:15px; background:#393951; color:#fff; padding:8px 10px; white-space:nowrap; border-radius:6px; font-size:11px; box-shadow:0 4px 12px #24243f15; }
button:focus-visible,a:focus-visible { outline:3px solid #b5b7ff; outline-offset:2px; }
/* 小屏使用遮罩目录，保留现有菜单入口，避免挤压工具操作区。 */
.navigation-backdrop { display:none; }
@media(max-width:980px) {
  .navigation-shell { display:none; }
  .navigation-shell.mobile-open { display:flex; position:fixed; inset:0 auto 0 0; width:min(310px,90vw); height:100dvh; z-index:40; }
  .navigation-backdrop { display:block; position:fixed; inset:0; z-index:35; padding:0; border:0; background:rgb(25 28 50 / 25%); }
  .directory-close { display:grid; place-items:center; }
}
@media(max-width:760px) { .navigation-rail { width:60px; } }
/* 短窗口仍可滚动到分类栏末尾的版本入口。 */
@media(max-height:650px) {
  .navigation-rail { overflow:hidden auto; scrollbar-width:thin; }
  .navigation-logo,.rail-separator,.category-rail,.navigation-rail-bottom { flex-shrink:0; }
}
@media(prefers-reduced-motion:reduce) { * { transition:none!important; } }
</style>
