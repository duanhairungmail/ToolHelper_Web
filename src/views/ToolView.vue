<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppLayout from '@/layouts/AppLayout.vue'
import ToolContent from '@/components/ToolContent.vue'
import VersionUpdateView from './VersionUpdateView.vue'
const route = useRoute()
const tool = computed(() => route.meta.tool)
</script>

<template>
  <AppLayout :tool="tool" :show-status="tool.id !== 'version-update'">
    <VersionUpdateView v-if="tool.id === 'version-update'" />
    <ToolContent v-else :tool-id="tool.id" />
  </AppLayout>
</template>
