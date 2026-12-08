<script setup>
import AppHeader from '@/components/AppHeader.vue'
import AppSidebar from '@/components/AppSidebar.vue'
import AppStatusBar from '@/components/AppStatusBar.vue'
import { useAppStore } from '@/stores/app'
const store = useAppStore()
defineProps({
  tool: { type: Object, required: true },
  showStatus: { type: Boolean, default: true }
})
</script>

<template>
  <div class="app" :class="{ 'directory-collapsed': !store.sidebarExpanded, 'blue-workbench': ['druid', 'kylin'].includes(tool.id) }">
    <AppSidebar />
    <main class="workspace">
      <AppHeader :tool="tool" />
      <div class="screen-content"><slot /></div>
      <AppStatusBar v-if="showStatus" />
    </main>
  </div>
</template>

<style scoped>
.app { grid-template-columns:310px minmax(0,1fr); }
.app.directory-collapsed { grid-template-columns:70px minmax(0,1fr); }
/* 蓝白主题限定在本次移植的两个工作台，菜单与弹窗保持相同强调色。 */
.blue-workbench { --bg:#fff; --accent:#377bcb; --border:#e1e7ee; --muted:#172033; background:#fff; }
.blue-workbench .screen-content { background:#fff; }
.blue-workbench :deep(.navigation-shell) { --nav-accent:#377bcb; --nav-line:#e6ebf2; }
.blue-workbench :deep(.navigation-rail) { background:#fff; }
.blue-workbench :deep(.rail-toggle:hover) { background:#edf4fd; color:#377bcb; border-color:#4b5563; }
.blue-workbench :deep(.category-button:hover) { background:#f4f8ff; color:#377bcb; }
.blue-workbench :deep(.category-button.selected:hover) { background:transparent; color:#377bcb; border-color:transparent; }
.blue-workbench :deep(.rail-monogram) { background:#edf4fd; border-color:#4b5563; color:#6a87ab; }
.blue-workbench :deep(.directory-tool:hover) { background:#f4f8ff; color:#3266c7; }
.blue-workbench :deep(.directory-tool.active) { background:#eef4fc; color:#377bcb; border-color:#4b5563; }
.blue-workbench :deep(.directory-tool.active .tool-icon) { color:#4e8ad3; }
.blue-workbench :deep(.tool-chevron) { color:#7f9bc0; }
.blue-workbench :deep(.navigation-shell button:focus-visible),
.blue-workbench :deep(.navigation-shell a:focus-visible) { outline-color:#80b9fb; }
@media(max-width:980px) { .app,.app.directory-collapsed { grid-template-columns:minmax(0,1fr); } }
</style>
