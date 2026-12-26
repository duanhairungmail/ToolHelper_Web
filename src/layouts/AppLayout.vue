<script setup>
import { computed, ref, watch } from 'vue'
import { softwareTools } from '@/config/tools'
import AppHeader from '@/components/AppHeader.vue'
import AppStatusBar from '@/components/AppStatusBar.vue'
import { useAppStore } from '@/stores/app'
const store = useAppStore()
const content = ref(null)
const props = defineProps({
  tool: { type: Object, required: true },
  showStatus: { type: Boolean, default: true }
})
const isSoftware = computed(() => softwareTools.some(item => item.id === props.tool.id))
const ownHeader = computed(() => isSoftware.value || ['api', 'mac', 'druid', 'kylin', 'remote', 'database', 'early-modbus-mqtt', 'meter-io-mqtt'].includes(props.tool.id))

watch(() => props.tool.id, () => {
  store.setStatus('就绪')
  content.value?.scrollTo(0, 0)
}, { immediate: true })
</script>

<template>
  <main class="workspace" :class="{ 'validation-workspace': ownHeader }">
    <AppHeader v-if="!ownHeader" :tool="tool" />
    <div ref="content" class="screen-content" :class="{ 'software-content': isSoftware }"><slot /></div>
    <AppStatusBar v-if="showStatus && !ownHeader" />
  </main>
</template>

<style scoped>
.workspace { min-height:0; grid-template-columns:minmax(0,1fr); }
.software-content { padding:0; container-type:inline-size }
.validation-workspace { grid-template-rows:minmax(0,1fr); background:#f3f6fb; }
</style>
