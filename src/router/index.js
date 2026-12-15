import { createRouter, createWebHistory } from 'vue-router'
import HomeView from '@/views/HomeView.vue'
import ToolView from '@/views/ToolView.vue'
import { tools } from '@/config/tools'

const routes = [
  { path: '/', name: 'home', component: HomeView },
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
  { path: '/:pathMatch(.*)*', redirect: '/' }
]

export default createRouter({
  history: createWebHistory(),
  routes
})
