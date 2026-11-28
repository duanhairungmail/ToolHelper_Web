const { test } = require('node:test')
const assert = require('node:assert/strict')
const { EditorSessions, equalSecret, localHostAllowed } = require('../security.cjs')

test('引导票据单次使用，编辑器会话超时撤销', () => {
  let now = 1000
  const sessions = new EditorSessions('instance', ['http://127.0.0.1:5173'], () => now)
  assert.throws(() => sessions.issue('https://evil.test'))
  const { ticket } = sessions.issue('http://127.0.0.1:5173')
  const session = sessions.consume(ticket)
  assert.ok(session)
  assert.equal(sessions.consume(ticket), undefined)
  assert.equal(sessions.find(session.token), session)
  now += 30 * 60_000
  assert.equal(sessions.find(session.token), undefined)
})
test('过期票据和超额会话被拒绝', () => {
  let now = 0
  const sessions = new EditorSessions('instance', ['http://localhost:5173'], () => now)
  const { ticket } = sessions.issue('http://localhost:5173')
  now = 30_000
  assert.equal(sessions.consume(ticket), undefined)
  for (let i = 0; i < 32; i++) sessions.issue('http://localhost:5173')
  assert.throws(() => sessions.issue('http://localhost:5173'), /LIMIT/)
})
test('Host和常量时间口令比较拒绝不匹配输入', () => {
  assert.equal(localHostAllowed('evil.test:1880', 1880), false)
  assert.equal(localHostAllowed('127.0.0.1:1880', 1880), true)
  assert.equal(equalSecret(undefined, 'secret'), false)
  assert.equal(equalSecret('secretx', 'secret'), false)
  assert.equal(equalSecret('secret', 'secret'), true)
})
