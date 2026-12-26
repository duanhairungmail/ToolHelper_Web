<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { softwareApi as api } from '../../api/software.js'
import { matchPackage, packageError, sizeText } from './packageModel.js'
import ServerPackages from './ServerPackages.vue'

const props = defineProps({ file: { type: File, required: true } })
const emit = defineEmits(['choose', 'close'])
const controller = new AbortController()
const task = ref(null)
const error = ref(packageError(props.file))
const pending = computed(() => !error.value && (!task.value || task.value.status === 'RUNNING'))
const verdict = computed(() => task.value && !pending.value && matchPackage(task.value))
let timer

async function check() {
  if (error.value) return
  try {
    const job = task.value ? await api.task(task.value.id) : await api.upload(props.file, controller.signal)
    if (controller.signal.aborted) {
      if (!task.value && job.status === 'RUNNING') await api.cancel(job.id)
      return
    }
    task.value = job
    if (job.status === 'RUNNING') timer = setTimeout(check, 800)
  } catch (e) {
    if (!controller.signal.aborted) error.value = e.message
    else if (task.value === null && e.code !== 'REQUEST_OUTCOME_UNKNOWN') console.warn('安装包检查状态未确认', e.code)
  }
}
function choose() {
  if (!verdict.value?.matched || error.value) return
  const { id, name, result } = task.value
  emit('choose', { ...result, name, inspectionId: id, verdict: verdict.value })
}
onMounted(check)
onUnmounted(() => {
  clearTimeout(timer)
  controller.abort()
  if (task.value?.status === 'RUNNING') {
    api.cancel(task.value.id).catch(e => console.warn('取消安装包检查未确认', e.code))
  }
})
</script>

<template>
  <div class="dialog-content">
    <strong class="filename">{{file.name}} · {{sizeText(file)}}</strong>
    <div v-if="pending" role="status" class="hint">{{task?.logs.at(-1) || '正在将安装包传给本机 Java 服务…'}}</div>
    <p v-else-if="error || !verdict?.matched" role="alert" class="red">{{error || verdict?.message}}</p>
    <ServerPackages v-if="task?.result" :task="task"/>
  </div>
  <div class="actions">
    <button class="control" @click="emit('close')">{{pending?'取消检查':'取消'}}</button>
    <button class="control primary" :disabled="!!error || !verdict?.matched" @click="choose">确认选择</button>
  </div>
</template>
<style scoped src="./workbench.css"></style>
<style scoped>
.filename { overflow-wrap:anywhere }
</style>
