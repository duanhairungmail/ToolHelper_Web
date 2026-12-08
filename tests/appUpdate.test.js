import test from 'node:test'
import assert from 'node:assert/strict'
import { createAppUpdateApi } from '../src/api/appUpdate.js'

test('应用更新 API 通过本机会话发送，检查可读取，变更 POST 使用幂等键且不重试', async () => {
  const calls = []
  let denied = false
  const api = createAppUpdateApi(async (url, options) => {
    calls.push({ url, options })
    if (url.endsWith('/session')) return { data: { token: 'token-1' } }
    if (denied) throw Object.assign(new Error('结果待核对'), { status: 0 })
    if (url.endsWith('/check')) return { data: { currentVersion: '1.0.1' } }
    return { data: { taskId: 'task-1', status: 'QUEUED' } }
  })
  assert.equal((await api.check()).currentVersion, '1.0.1')
  assert.equal((await api.download('selection-1')).taskId, 'task-1')
  const post = calls.find(call => call.url.endsWith('/download'))
  assert.equal(post.options.method, 'POST')
  assert.equal(post.options.headers['X-ToolHelper-Session'], 'token-1')
  assert.match(post.options.headers['Idempotency-Key'], /^[0-9a-f-]{36}$/i)
  denied = true
  await assert.rejects(api.apply('task-1'), /结果待核对/)
  assert.equal(calls.filter(call => call.url.endsWith('/apply')).length, 1)
})
