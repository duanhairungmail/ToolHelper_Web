<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { catalog, searchTools, toggleId, useNavigation } from '@/stores/navigation'
import Icon from './WorkbenchIcon.vue'

const labels = { edit: '管理常用工具', search: '快速查找', keys: '键盘快捷键' }
const shortcuts = [['快速查找工具', 'Ctrl K'], ['展开或收起菜单', 'Ctrl B'], ['选择搜索结果', '↑ ↓'], ['打开选中工具', 'Enter'], ['关闭弹窗或菜单', 'Esc']]
const props = defineProps({ mode: { type: String, required: true } })
defineEmits(['close'])
const router = useRouter()
const navigation = useNavigation()
const panel = ref(null)
const input = ref(null)
const query = ref('')
const cursor = ref(0)
const draft = ref([...navigation.favorites])
const results = computed(() => props.mode === 'search' ? searchTools(query.value) : catalog)

function select(id) {
  if (props.mode === 'edit') {
    draft.value = toggleId(draft.value, id)
    return
  }
  panel.value.close()
  router.push({ name: id })
}

function selectResult(event) {
  if (event.isComposing) return
  // 关闭原生对话框后焦点会回到原按钮，避免本次回车再次激活它。
  event.preventDefault()
  const tool = results.value[cursor.value]
  if (tool) select(tool.id)
}

async function step(delta) {
  const count = results.value.length
  if (!count) return
  cursor.value = (cursor.value + delta + count) % count
  await nextTick()
  panel.value?.querySelector('.highlight')?.scrollIntoView({ block: 'nearest' })
}

onMounted(() => {
  panel.value.showModal()
  input.value?.focus()
})
</script>

<template>
  <dialog ref="panel" class="nav-surface" :aria-label="labels[mode]" @click.self="panel.close()" @close="$emit('close')">
    <article class="dialog-content">
      <header>
        <h2>{{ labels[mode] }}</h2>
        <button class="icon-btn" aria-label="关闭" @click="panel.close()"><Icon name="close" /></button>
      </header>
      <label v-if="mode === 'search'" class="search">
        <Icon name="search" />
        <input ref="input" v-model="query" type="search" aria-label="搜索工具" placeholder="输入名称、分类或协议，如 SSH"
          @input="cursor = 0" @keydown.down.prevent="step(1)" @keydown.up.prevent="step(-1)"
          @keydown.enter="selectResult" />
        <kbd>Esc</kbd>
      </label>
      <template v-if="mode === 'keys'">
        <div v-for="[label, key] in shortcuts" :key="key" class="key-row">{{ label }}<kbd>{{ key }}</kbd></div>
      </template>
      <div v-else :key="query" class="options">
        <button v-for="(tool, index) in results" :key="tool.id" :class="{ highlight: mode === 'search' && cursor === index }"
          :aria-pressed="mode === 'edit' ? draft.includes(tool.id) : null" @click="select(tool.id)">
          <Icon :name="tool.icon" />{{ tool.name }}
          <Icon v-if="mode === 'edit'" name="star" :filled="draft.includes(tool.id)" />
          <small v-else>{{ tool.group }}</small>
        </button>
        <p v-if="!results.length">没有匹配的工具，请换个关键词试试。</p>
      </div>
      <footer v-if="mode === 'edit'">
        <span>已选 {{ draft.length }} 个工具</span>
        <button class="save" @click="navigation.setFavorites(draft); panel.close()">保存</button>
      </footer>
    </article>
  </dialog>
</template>

<style scoped src="@/assets/styles/navigation.css"></style>
<style scoped>
.search { display:flex; align-items:center; justify-content:flex-start; background:white; padding:0 13px 0 17px; gap:12px; border:1px solid #d2e6e4; height:50px; border-radius:10px; color:#637989 }
.search kbd { margin-left:auto }
.search:hover,.search:focus-within { border-color:#61bfb3; box-shadow:0 0 0 3px #30b8a21a }
/* 搜索和编辑常用共用原生模态框，支持 Esc 退出。 */
dialog { color:inherit; width:min(540px,92vw); padding:0; border:none; border-radius:16px; box-shadow:0 18px 80px #102d4540 }
dialog::backdrop { background:#162f4559; backdrop-filter:blur(3px) }
.dialog-content { padding:20px; display:flex; flex-direction:column; max-height:85dvh }
.dialog-content header,.dialog-content footer,.key-row { display:flex; align-items:center; justify-content:space-between }
.dialog-content header { margin-bottom:14px }
.dialog-content .search { flex:none; margin-bottom:10px }
.search input { flex:1; min-width:0; outline:0; color:#183148 }
.options { overflow:auto; max-height:49dvh; overscroll-behavior:contain }
.options button { width:100%; border-radius:8px; padding:12px; gap:12px; justify-content:flex-start; text-align:left }
.options button>*:last-child { margin-left:auto }
.options button svg { color:#597483 }
.options .highlight { background:var(--tint); color:var(--accent) }
.options p { text-align:center; padding:24px 0; color:var(--muted) }
.dialog-content footer { padding-top:16px; border-top:1px solid var(--line); color:var(--muted) }
.save { background:var(--accent); color:white; padding:8px 28px; border-radius:8px }
.key-row { padding:10px 0 }
.options button:hover { background:#f7fbfb }
.options [aria-pressed=true] svg:last-child { color:#eea824 }
@media(max-width:640px) {
  h2 { font-size:16px; gap:7px }
  .options small { display:none }
  .dialog-content { padding:14px }
}
</style>
