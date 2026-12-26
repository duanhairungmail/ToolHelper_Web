import { reactive } from 'vue'
import { tools, toolGroups } from '../config/tools.js'

const defaultFavorites = ['remote', 'database', 'api', 'serial']
const recentLimit = 8
const display = {
  remote: ['remote', 'green', 'SSH · SFTP · RDP · VNC'],
  database: ['database', 'blue', 'MySQL · PostgreSQL'],
  api: ['code', 'violet', 'API · MQTT'],
  mac: ['network', 'orange', 'IPv4 · ARP'],
  nodered: ['flow', 'red', '可视化流程编排'],
  'early-modbus-mqtt': ['chip', 'green', 'MQTT · Modbus RTU'],
  'meter-io-mqtt': ['meter', 'blue', 'MQTT · 电表 · I/O'],
  software: ['package', 'blue', '站端部署 · ZIP'],
  'software-environment': ['pulse', 'green', '主机 · SSH'],
  'software-uninstall': ['uninstall', 'red', '卸载范围 · 数据保留'],
  'software-verify': ['shield', 'green', '组件 · 服务'],
  'software-history': ['history', 'violet', '本次操作日志'],
  druid: ['scan', 'red', 'Druid'],
  kylin: ['shield', 'green', 'KylinOS'],
  serial: ['serial', 'orange', 'COM · 串口收发'],
  modbus: ['server', 'blue', 'Modbus RTU'],
  ping: ['pulse', 'green', '网络连通性'],
  cron: ['clock', 'orange', '定时任务'],
  sql: ['sql', 'violet', 'SQL 生成与格式化'],
  aes: ['lock', 'blue', 'AES · CBC · GCM']
}
export const catalog = tools.map(tool => {
  const [icon, color, caption] = display[tool.id] || ['grid', 'green', tool.group]
  return { ...tool, icon, color, caption }
})
export const groups = toolGroups.map(name => ({
  name, items: catalog.filter(tool => tool.group === name)
}))
const byId = new Map(catalog.map(tool => [tool.id, tool]))

export function searchTools(query) {
  const words = query.trim().toLowerCase().split(/\s+/)
  return catalog.filter(tool => {
    const text = [tool.name, tool.group, tool.keywords, tool.id, tool.caption].join(' ').toLowerCase()
    return words.every(word => text.includes(word))
  })
}

export function toggleId(ids, id) {
  return ids.includes(id) ? ids.filter(item => item !== id) : [...ids, id]
}

const home = { id: 'home', name: '工具总览', icon: 'home' }
const version = { id: 'version-update', name: '版本更新', icon: 'info' }

// 兼容原先只保存 ID 的记录，不为旧记录补造访问时间。
function normalizeHistory(entries) {
  const records = new Map()
  for (const entry of entries) {
    const id = typeof entry === 'string' ? entry : entry?.id
    if (!byId.has(id) || records.has(id)) continue
    const at = entry?.at
    records.set(id, { id, at: Number.isFinite(at) && at > 0 && at <= Date.now() ? at : null })
    if (records.size === recentLimit) break
  }
  return [...records.values()]
}

export function createNavigation(getStorage = () => window.localStorage) {
  function normalize(ids) {
    return [...new Set(ids)].filter(id => byId.has(id))
  }

  function load(key, defaults) {
    try {
      const ids = JSON.parse(getStorage().getItem('toolhelper.' + key))
      if (Array.isArray(ids)) return ids
    } catch (error) {
      console.warn('无法读取导航设置', key, error)
    }
    return defaults
  }

  function save(key, ids) {
    try {
      getStorage().setItem('toolhelper.' + key, JSON.stringify(ids))
    } catch (error) {
      console.warn('导航设置仅在当前页面生效', key, error)
    }
  }

  return reactive({
    tabs: [home],
    favorites: normalize(load('favorites', defaultFavorites)),
    history: normalizeHistory(load('recent', [])),
    get recent() { return this.history.map(record => record.id) },
    get favoriteTools() { return this.favorites.map(id => byId.get(id)) },
    get recentTools() {
      return this.history.map(({ id, at }) => ({ ...byId.get(id), at }))
    },
    setFavorites(ids) {
      this.favorites = normalize(ids)
      save('favorites', this.favorites)
    },
    toggleFavorite(id) {
      this.setFavorites(toggleId(this.favorites, id))
    },
    // 路由确认后才增加标签和历史。标签不缓存组件，避免后台轮询和会话重复。
    visit(id) {
      const tab = id === version.id ? version : byId.get(id)
      if (!tab) return
      if (!this.tabs.some(item => item.id === id)) this.tabs.push(tab)
      if (id === version.id) return
      this.history = [{ id, at: Date.now() }, ...this.history.filter(item => item.id !== id)].slice(0, recentLimit)
      save('recent', this.history)
    },
    async closeTab(id, activeId, navigate) {
      const index = this.tabs.findIndex(tab => tab.id === id)
      if (index <= 0) return
      if (activeId === id) {
        const next = this.tabs[index + 1] || this.tabs[index - 1]
        // 离开守卫取消导航时保留当前标签。
        if (await navigate(next.id)) return
      }
      this.tabs = this.tabs.filter(tab => tab.id !== id)
    }
  })
}

let navigation
export function useNavigation() {
  return navigation ??= createNavigation()
}
