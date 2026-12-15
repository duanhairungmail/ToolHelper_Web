import test from 'node:test'
import assert from 'node:assert/strict'
import { catalog, createNavigation, searchTools } from '../src/stores/navigation.js'

function storageFixture() {
  const data = new Map()
  const storage = {
    getItem: key => data.get(key) ?? null,
    setItem: (key, value) => data.set(key, value)
  }
  return () => storage
}

test('常用工具可清空，刷新后保持选择顺序，不恢复默认项', () => {
  const storage = storageFixture()
  const nav = createNavigation(storage)
  assert.deepEqual(nav.favorites, ['remote', 'database', 'api', 'serial'])
  nav.setFavorites([])
  const restored = createNavigation(storage)
  assert.deepEqual(restored.favoriteTools, [])
  for (const id of ['cron', 'api', 'mac', 'api']) restored.toggleFavorite(id)
  assert.deepEqual(createNavigation(storage).favoriteTools.map(tool => tool.id), ['cron', 'mac'])
})

test('最近使用只记录工具，重复访问移到最前，最多保留八项', () => {
  const storage = storageFixture()
  const nav = createNavigation(storage)
  assert.deepEqual(nav.recentTools, [])
  const ids = catalog.slice(0, 10).map(tool => tool.id)
  for (const id of [...ids, ids[3], 'home', 'version-update']) nav.visit(id)
  const expected = [ids[3], ...ids.slice(4).reverse(), ids[2]]
  assert.deepEqual(createNavigation(storage).recentTools.map(tool => tool.id), expected)
})

test('读取本地记录时去除过期、重复及非字符串 ID', () => {
  const storage = storageFixture()
  storage().setItem('toolhelper.recent', JSON.stringify(['mac', 'old', 'mac', null, {}, 'api']))
  assert.deepEqual(createNavigation(storage).recent, ['mac', 'api'])
})

test('浏览器禁用存储时仍可在当前页面使用收藏和最近使用', t => {
  const warn = t.mock.method(console, 'warn', () => {})
  const nav = createNavigation(() => { throw new Error('Storage disabled') })
  nav.setFavorites(['api'])
  nav.visit('cron')
  assert.deepEqual(nav.favorites, ['api'])
  assert.deepEqual(nav.recent, ['cron'])
  assert.ok(warn.mock.callCount() > 0)
})

test('搜索支持组合分类、名称和协议，不区分大小写', () => {
  assert.deepEqual(searchTools(' 连接  sSh ').map(tool => tool.id), ['remote'])
  assert.deepEqual(searchTools('调试 gCm').map(tool => tool.id), ['aes'])
  assert.deepEqual(searchTools('无此工具'), [])
  assert.equal(searchTools(' ').length, catalog.length)
})

test('工具标签去重，关闭当前项先选右邻再选左邻，固定总览不可关闭', async () => {
  const nav = createNavigation(storageFixture())
  for (const id of ['remote', 'api', 'version-update', 'remote']) nav.visit(id)
  const ids = () => nav.tabs.map(tab => tab.id)
  assert.deepEqual(ids(), ['home', 'remote', 'api', 'version-update'])
  await nav.closeTab('home', 'remote', assert.fail)
  await nav.closeTab('api', 'remote', assert.fail)
  assert.deepEqual(ids(), ['home', 'remote', 'version-update'])
  const navigate = id => { nav.visit(id) }
  await nav.closeTab('remote', 'remote', id => {
    assert.equal(id, 'version-update')
    navigate(id)
  })
  await nav.closeTab('version-update', 'version-update', id => {
    assert.equal(id, 'home')
    navigate(id)
  })
  assert.deepEqual(ids(), ['home'])
})

test('路由守卫拒绝离开时不关闭标签，也不改变最近使用', async () => {
  const nav = createNavigation(storageFixture())
  nav.visit('mac')
  await nav.closeTab('mac', 'mac', async () => new Error('导航已取消'))
  assert.deepEqual(nav.tabs.map(tab => tab.id), ['home', 'mac'])
  assert.deepEqual(nav.recent, ['mac'])
})

test('旧访问记录保留顺序，不补造时间；重新访问后保存时间但不恢复后台标签', () => {
  const storage = storageFixture()
  storage().setItem('toolhelper.recent', JSON.stringify(['api', 'mac']))
  const nav = createNavigation(storage)
  assert.equal(nav.recentTools[0].at, null)
  nav.visit('mac')
  const restored = createNavigation(storage)
  assert.deepEqual(restored.recent, ['mac', 'api'])
  assert.ok(restored.recentTools[0].at > 0)
  assert.equal(restored.recentTools[1].at, null)
  assert.deepEqual(restored.tabs.map(tab => tab.id), ['home'])
})
