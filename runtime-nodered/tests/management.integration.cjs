const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')

test('Java管理API：真实更新/快照/停止/移除/重装保留流程数据与凭据', { timeout: 180_000 }, async () => {
  const base = process.env.NODERED_TEST_SERVICE
  assert.equal(base, 'http://127.0.0.1:18088', '仅允许显式隔离服务')
  const session = await (await fetch(base + '/api/v1/session', { headers: { 'X-ToolHelper-Client': 'web' } })).json()
  const token = session.data.token
  async function api(endpoint, body) {
    const response = await fetch(base + '/api/v1/nodered/' + endpoint, {
      headers: { 'X-ToolHelper-Session': token, 'Content-Type': 'application/json', 'Idempotency-Key': crypto.randomUUID() },
      ...(body === undefined ? {} : { method: 'POST', body: JSON.stringify(body) })
    })
    const json = await response.json()
    if (!response.ok) throw Object.assign(new Error(json.error?.message), { code: json.error?.code })
    return json.data
  }
  async function command(action, body = {}) {
    if (action === 'stop') body = { ...body, expectedInstanceId: (await api('status')).instanceId }
    let task = await api(action, body)
    while (['RUNNING', 'QUEUED'].includes(task.status)) {
      await new Promise(resolve => setTimeout(resolve, 300))
      task = await api('tasks/' + task.taskId)
    }
    assert.equal(task.status, 'SUCCEEDED', task.error?.code + ': ' + task.message)
    return task
  }
  const initial = await api('status')
  assert.ok(initial.dataDirectory.replaceAll('\\', '/').includes('/.runtime/nodered-acceptance/'), '拒绝修改正式数据目录')
  if (initial.engine === 'RUNNING') await command('stop', { confirmed: true })
  const sentinel = path.join(initial.dataDirectory, 'lib', 'flows', 'acceptance.txt')
  await fs.mkdir(path.dirname(sentinel), { recursive: true }); await fs.writeFile(sentinel, 'preserved-test-data')
  const secretPath = path.resolve(initial.dataDirectory, '../managed/secrets.json')
  const beforeSecret = await fs.readFile(secretPath)
  let status = await api('status'), update = await api('update-check')
  const updated = await command('update', { confirmed: true, expectedRevision: status.installation.revision, expectedBuildId: update.release.buildId })
  status = await api('status')
  assert.equal(status.engine, 'STOPPED')
  assert.equal(status.installation.release.buildId, update.release.buildId)
  assert.equal(await fs.readFile(path.join(status.snapshotDirectory, updated.taskId, 'user-data/lib/flows/acceptance.txt'), 'utf8'), 'preserved-test-data')
  assert.deepEqual(await fs.readFile(secretPath), beforeSecret)
  await command('prepare', { confirmed: true })
  assert.equal((await api('status')).engine, 'RUNNING')
  await assert.rejects(api('stop', { confirmed: true, expectedInstanceId: crypto.randomUUID() }), { code: 'NODERED_INSTANCE_CHANGED' })
  await assert.rejects(api('update', { confirmed: true, expectedRevision: status.installation.revision, expectedBuildId: update.release.buildId }), { code: 'NODERED_STOP_REQUIRED' })
  await command('stop', { confirmed: true })
  status = await api('status')
  await command('remove-environment', { confirmed: true, expectedRevision: status.installation.revision })
  assert.equal((await api('status')).installed, false)
  assert.deepEqual(await fs.readFile(secretPath), beforeSecret)
  assert.equal(await fs.readFile(sentinel, 'utf8'), 'preserved-test-data')
  await command('prepare', { confirmed: true })
  assert.equal((await api('status')).engine, 'RUNNING')
  assert.deepEqual(await fs.readFile(secretPath), beforeSecret)
  await command('stop', { confirmed: true })
})
