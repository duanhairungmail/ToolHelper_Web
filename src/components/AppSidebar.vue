<script setup>
import { nextTick, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { groups, toggleId } from '@/stores/navigation'
import { appVersion } from '@/config/version'
import logo from '@/assets/logo.png'
import Icon from './WorkbenchIcon.vue'

const props = defineProps({ compact: Boolean, drawer: Boolean })
defineEmits(['close'])
const route = useRoute()
const folded = ref([])
const sidebar = ref(null)

// 从标签、搜索或浏览器历史进入工具时，让对应分组和选中项可见。
watch(() => route.name, () => {
  folded.value = folded.value.filter(name => name !== route.meta.tool?.group)
}, { immediate: true })

watch([() => route.name, () => props.compact, () => props.drawer], async () => {
  await nextTick()
  if (props.drawer) sidebar.value?.querySelector('button')?.focus()
  sidebar.value?.querySelector('[aria-current]')?.scrollIntoView({ block: 'nearest' })
}, { immediate: true })
</script>

<template>
  <aside id="tool-directory" ref="sidebar" class="nav-surface" :class="{ compact, drawer }" aria-label="工具菜单">
    <header class="wordmark">
      <img :src="logo" alt="" /><strong>ToolHelper</strong>
      <button class="mobile icon-btn" aria-label="关闭菜单" @click="$emit('close')"><Icon name="close" /></button>
    </header>
    <RouterLink class="entry overview" to="/" @click="$emit('close')">
      <Icon name="grid" :size="19" /><span>工具总览</span>
    </RouterLink>
    <nav class="directory" aria-label="分类目录">
      <section v-for="group in groups" :key="group.name">
        <button class="group-head" :aria-expanded="!folded.includes(group.name)" @click="folded = toggleId(folded, group.name)">
          {{ group.name }}<Icon name="down" :size="15" />
        </button>
        <div class="children" :class="{ folded: folded.includes(group.name) }">
          <RouterLink v-for="tool in group.items" :key="tool.id" class="entry" :to="{ name: tool.id }" @click="$emit('close')">
            <Icon :name="tool.icon" /><span>{{ tool.name }}</span>
          </RouterLink>
        </div>
      </section>
    </nav>
    <footer>
      <RouterLink class="entry" :to="{ name: 'version-update' }" @click="$emit('close')">
        <Icon name="info" /><span>关于与更新</span><small>v{{ appVersion }}</small>
      </RouterLink>
    </footer>
  </aside>
</template>

<style scoped src="@/assets/styles/navigation.css"></style>
<style scoped>
.mobile { display:none }
/* 将分类和入口放在同一列，只有目录中段需要滚动。 */
aside { display:flex; flex-direction:column; min-width:0; min-height:0; background:white; border-right:1px solid var(--line) }
.wordmark { display:flex; gap:10px; align-items:center; height:var(--bar); padding:0 22px; flex:none }
.wordmark img { width:32px; height:32px; object-fit:contain }
.wordmark strong { font-size:21px; letter-spacing:-.6px; color:#1b394e }
.directory { flex:1; padding:0 12px 8px; overflow:auto; overscroll-behavior:contain }
.entry { width:100%; min-height:37px; gap:12px; justify-content:flex-start; padding:6px 13px; text-align:left; color:#364b5e; border-radius:8px; white-space:nowrap }
.entry svg { color:#688093 }
.entry:hover,.group-head:hover { color:#126e69; background:#f2f7f8 }
.entry[aria-current] { background:var(--tint); color:var(--accent); font-weight:600 }
.entry:hover svg,.entry[aria-current] svg { color:inherit }
.overview { margin:10px 12px 4px; width:auto; flex:none; min-height:42px; font-size:15px }
.group-head { width:100%; justify-content:space-between; padding:6px 12px; color:#607587; font-size:12px; font-weight:550; margin:8px 0 3px; border-radius:7px }
.group-head svg { transition:transform .16s }
.group-head[aria-expanded=false] svg { transform:rotate(-90deg) }
.folded { display:none }
aside footer { flex:none; padding:9px 12px; border-top:1px solid var(--line) }
aside small { margin-left:auto; font:12px "Segoe UI",sans-serif; background:#f0f4f7; padding:3px 7px; border-radius:6px }
@media(min-width:821px) and (max-height:875px) {
  .group-head { margin:6px 0 1px; padding-block:5px }
  .entry { min-height:clamp(31px,calc((100dvh - 303px)/15),36px); padding-block:4px }
  .overview { margin-top:5px; min-height:38px }
  aside footer { padding-block:6px }
}
@media(min-width:821px) {
  .compact .wordmark,.compact .entry { justify-content:center; padding-inline:0 }
  .compact :is(strong,small,.group-head) { display:none }
  .compact .entry span { position:fixed; left:62px; z-index:20; pointer-events:none; opacity:0; padding:6px 11px; border-radius:6px; background:#193b4b; color:white; font-size:13px; font-weight:400 }
  .compact .entry:is(:hover,:focus-visible) span { opacity:1 }
  .compact .children { display:block }
  .compact .directory section { border-top:1px solid var(--line); padding-top:5px; margin-top:5px }
  .compact .directory { padding-inline:10px }
}
@media(max-width:820px) {
  aside { display:none }
  .mobile { display:flex; margin-left:auto }
  aside.drawer { display:flex; position:fixed; inset:0 auto 0 0; width:min(286px,88vw); z-index:61 }
  .entry { min-height:42px }
  .wordmark { padding:0 12px 0 22px }
}
</style>
