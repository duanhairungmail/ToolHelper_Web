<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
import { catalog, groups, useNavigation } from '@/stores/navigation'
import Icon from '@/components/WorkbenchIcon.vue'
import ToolArt from '@/components/ToolArt.vue'
import ToolDialog from '@/components/ToolDialog.vue'

const softwareTools = groups.find(group => group.name === '软件安装与卸载').items
const navigation = useNavigation()
const mode = ref('')
const grid = ref(false)
const now = ref(Date.now())
const minute = 60000
let timer

function lastUsed(at) {
  if (!at) return '—'
  const minutes = Math.floor((now.value - at) / minute)
  if (minutes < 1) return '刚刚'
  if (minutes < 60) return minutes + ' 分钟前'
  const date = new Date(at)
  const clock = date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false })
  const today = new Date(now.value)
  if (date.toDateString() === today.toDateString()) return '今天 ' + clock
  today.setDate(today.getDate() - 1)
  if (date.toDateString() === today.toDateString()) return '昨天 ' + clock
  return date.toLocaleDateString('zh-CN') + ' ' + clock
}

onMounted(() => { timer = window.setInterval(() => { now.value = Date.now() }, minute) })
onUnmounted(() => window.clearInterval(timer))
</script>

<template>
  <main class="home nav-surface">
    <div class="content">
      <section class="hero">
        <ToolArt />
        <h1>工具工作台</h1>
        <button class="search" @click="mode = 'search'">
          <Icon name="search" :size="20" /><span>搜索 {{ catalog.length }} 个工具，输入名称或协议</span><kbd>Ctrl K</kbd>
        </button>
      </section>
      <section>
        <div class="section-head">
          <h2><Icon name="star" class="gold" filled :size="20" />常用工具</h2>
          <button class="subtle" @click="mode = 'edit'"><Icon name="sliders" :size="16" />管理常用</button>
        </div>
        <div class="cards">
          <RouterLink v-for="tool in navigation.favoriteTools" :key="tool.id" class="card" :to="{ name: tool.id }">
            <span :class="['tile', tool.color]"><Icon :name="tool.icon" :size="24" /></span>
            <span><b>{{ tool.name }}</b><small>{{ tool.caption }}</small></span>
          </RouterLink>
          <button v-if="!navigation.favorites.length" class="card add" @click="mode = 'edit'"><Icon name="plus" />添加常用工具</button>
        </div>
      </section>
      <section>
        <div class="section-head"><h2><Icon name="package" :size="21" />软件安装与卸载</h2></div>
        <div class="software-links">
          <RouterLink v-for="tool in softwareTools" :key="tool.id" class="card" :to="{ name: tool.id }">
            <span :class="['tile', tool.color]"><Icon :name="tool.icon" /></span>{{ tool.name }}
          </RouterLink>
        </div>
      </section>
      <section>
        <div class="section-head">
          <h2><Icon name="history" :size="21" />最近使用</h2>
          <div class="switch">
            <button v-for="(name, index) in ['list', 'grid']" :key="name" :aria-label="index ? '网格视图' : '列表视图'"
              :aria-pressed="grid === !!index" @click="grid = !!index"><Icon :name="name" :size="17" /></button>
          </div>
        </div>
        <div class="recents" :class="{ grid: grid && navigation.recent.length }">
          <p v-if="!navigation.recent.length" class="empty">暂无使用记录，打开工具后会在这里显示。</p>
          <div v-else class="cols labels"><span>工具名称</span><span>所属分类</span><span>上次使用</span><span>常用</span></div>
          <div v-for="tool in navigation.recentTools" :key="tool.id" class="cols recent">
            <RouterLink class="row-name" :to="{ name: tool.id }">
              <span :class="['tile', tool.color]"><Icon :name="tool.icon" :size="18" /></span>{{ tool.name }}
            </RouterLink>
            <span class="group">{{ tool.group }}</span><span class="time">{{ lastUsed(tool.at) }}</span>
            <button class="icon-btn favorite" :aria-label="(navigation.favorites.includes(tool.id) ? '移出常用 ' : '加入常用 ') + tool.name"
              :aria-pressed="navigation.favorites.includes(tool.id)" @click="navigation.toggleFavorite(tool.id)">
              <Icon name="star" :filled="navigation.favorites.includes(tool.id)" />
            </button>
          </div>
        </div>
      </section>
    </div>
    <ToolDialog v-if="mode" :mode="mode" @close="mode = ''" />
  </main>
</template>

<style scoped src="@/assets/styles/navigation.css"></style>
<style scoped>
h1 { font-size:clamp(26px,2.1vw,34px); letter-spacing:.03em; line-height:1.35 }
.home { background:#f5f8fa; scrollbar-width:thin }
.empty { padding:36px 12px; text-align:center; color:var(--muted) }
main { overflow:auto; overscroll-behavior:contain }
.content { width:min(100%,1270px); margin:auto; padding:clamp(20px,2.3vw,38px) clamp(22px,2.7vw,46px) 36px }
.hero { position:relative; isolation:isolate; padding:clamp(28px,2.6vw,40px) 3.7%; background:linear-gradient(106deg,#e2f7f2,#ddf7f3 56%,#c7efef); border:1px solid #c9ebe7; border-radius:16px; overflow:hidden }
.art { position:absolute; height:100%; right:0; top:0; width:48%; z-index:-1; pointer-events:none }
.hero h1 { color:#103e46; margin-bottom:19px }
.search { display:flex; align-items:center; justify-content:flex-start; background:white; padding:0 13px 0 17px; gap:12px; border:1px solid #d2e6e4; height:50px; border-radius:10px; color:#637989 }
.hero .search { width:min(54%,510px); box-shadow:0 3px 9px #2076680b }
.search kbd { margin-left:auto }
.search:hover,.search:focus-within { border-color:#61bfb3; box-shadow:0 0 0 3px #30b8a21a }
.section-head { display:flex; justify-content:space-between; align-items:center; margin:26px 0 12px; min-height:34px }
h2 svg { color:var(--accent) }
.gold,.favorite[aria-pressed=true] { color:#eea824 }
.subtle { padding:6px 10px; color:#4e6374; font-size:13px; border-radius:7px; gap:6px }
.cards,.recents.grid { display:grid; grid-template-columns:repeat(4,minmax(0,1fr)); gap:15px }
.card,.recents:not(.grid),.grid .recent { background:white; border:1px solid var(--line); border-radius:12px; box-shadow:var(--shadow) }
.card { text-align:left; justify-content:flex-start; padding:18px; min-height:94px; gap:14px }
.card:hover,.grid .recent:hover { border-color:#85cdc4; box-shadow:0 4px 14px #117d7012 }
.card b { font-size:15px; font-weight:600 }
.card small { display:block; margin-top:4px }
.software-links { display:grid; grid-template-columns:repeat(auto-fit,minmax(132px,1fr)); gap:10px }
.software-links .card { min-height:58px; padding:10px; gap:9px; font-size:14px; font-weight:600 }
.software-links .tile { width:32px; border-radius:9px }
.card.add { border-style:dashed; justify-content:center; color:var(--accent) }
.tile { display:inline-grid; place-items:center; flex:none; width:46px; aspect-ratio:1; border-radius:12px; background:var(--pale); color:var(--ink) }
.green { --pale:#def7ee; --ink:#048671 }
.blue { --pale:#e4f0ff; --ink:#3478da }
.violet { --pale:#f0eaff; --ink:#8057d2 }
.orange { --pale:#fff0de; --ink:#ce761c }
.red { --pale:#ffe8ea; --ink:#d35563 }
.switch { display:flex; background:#e9eef2; padding:3px; border-radius:8px }
.switch button { width:32px; height:26px; border-radius:6px; color:var(--muted) }
.switch [aria-pressed=true] { background:white; box-shadow:0 1px 4px #17344f17; color:var(--accent) }
.recents { overflow:hidden }
.cols { display:grid; align-items:center; grid-template-columns:minmax(240px,1.7fr) 1fr 1fr 38px; padding:0 clamp(16px,1.7vw,28px); gap:8px }
.labels { background:#f9fbfc; color:#627789; font-size:13px; height:40px }
.labels span:last-child { text-align:center }
.recent { min-height:54px; border-top:1px solid #edf1f4 }
.recent:hover { background:#f7fbfb }
.row-name { justify-content:flex-start; text-align:left; gap:12px; font-weight:500; align-self:stretch }
.row-name:hover { color:var(--accent) }
.row-name .tile { width:32px; border-radius:8px }
.recent .group,.time { font-size:13px; color:#607587 }
.favorite { justify-self:center; color:#9aaab8 }
.favorite:hover { background:#fff6df; color:#d68a00 }
.grid .labels,.grid .group { display:none }
.recents.grid { grid-template-columns:repeat(3,minmax(0,1fr)) }
.grid .recent { grid-template-columns:1fr auto; gap:4px; padding:15px }
.grid .favorite { grid-column:2; grid-row:1/3 }
.grid .time { padding-left:44px }
@media(max-width:1260px) {
  .cards { gap:10px }
  .card { padding:13px; gap:10px; min-height:86px }
  .card .tile { width:40px }
  .card b { font-size:14px }
  .card small { font-size:11px }
}
@media(max-width:1140px) {
  .cards,.recents.grid { grid-template-columns:repeat(2,minmax(0,1fr)) }
  .hero .search { width:60%; font-size:13px }
  .hero .art { width:43%; right:-2% }
  .card small { font-size:12px }
  .card { min-height:74px }
}
@media(max-width:925px) {
  .hero .search kbd { display:none }
  .cols { grid-template-columns:1.65fr 1fr .82fr 36px; padding:0 12px }
  .row-name { gap:8px }
  .grid .time { padding-left:40px }
}
@media(max-width:820px) {
  .content { padding:18px }
}
@media(max-width:640px) {
  .content { padding:14px }
  .hero { padding:30px 16px 16px }
  .hero h1 { margin-bottom:30px; font-size:23px }
  .hero .art { width:224px; height:96px; right:-27px; top:0 }
  .hero .search { width:100%; height:44px; padding:0 11px; gap:8px }
  .section-head { margin:18px 0 8px }
  h2 { font-size:16px; gap:7px }
  .card { flex-direction:column; align-items:flex-start; justify-content:center; padding:12px; gap:7px; min-height:108px }
  .card .tile { width:34px; border-radius:9px }
  .card .tile svg { width:20px }
  .card small { margin-top:1px; font-size:11px }
  .labels,.recent .group { display:none }
  .recent { grid-template-columns:1fr auto 34px; gap:4px; min-height:58px; padding:0 8px 0 12px }
  .recent:first-of-type,.labels+.recent { border-top:none }
  .time { font-size:11px }
  .row-name { font-size:13px }
  .recents.grid { gap:10px }
  .grid .recent { padding:10px; position:relative; grid-template-columns:1fr }
  .grid .row-name { flex-direction:column; align-items:flex-start }
  .grid .time { padding-left:0 }
  .grid .favorite { position:absolute; top:8px; right:6px }
}
@media(max-width:370px) {
  .hero .art { width:180px; right:-24px }
  .hero .search { font-size:12px }
  .card small { font-size:10px }
  .recents:not(.grid) .time { display:none }
  .recent { grid-template-columns:1fr auto }
}
</style>
