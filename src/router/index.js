import { createRouter, createWebHistory } from 'vue-router'
import ToolView from '@/views/ToolView.vue'
import { tools } from '@/config/tools'

const routes = [
  { path: '/', redirect: '/tools/remote' },
  ...tools.map((tool) => ({
    path: `/tools/${tool.id}`,
    name: tool.id,
    component: ToolView,
    meta: { tool }
  })),
  {
    path: '/tools/version-update',
    name: 'version-update',
    component: ToolView,
    meta: { tool: { id: 'version-update', name: '版本更新', lead: '查看 ToolHelper 当前版本和更新说明。' } }
  },
  { path: '/:pathMatch(.*)*', redirect: '/tools/remote' }
]

export default createRouter({
  history: createWebHistory(),
  routes
})
