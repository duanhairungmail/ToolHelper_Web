const crypto = require('node:crypto')

const randomToken = () => crypto.randomBytes(32).toString('base64url')
function equalSecret(actual, expected) {
  if (typeof actual !== 'string' || typeof expected !== 'string') return false
  const a = Buffer.from(actual), b = Buffer.from(expected)
  return a.length === b.length && crypto.timingSafeEqual(a, b)
}

/** 引导票据单次消费；编辑器token独立于Java会话且只保存在当前宿主内存。 */
class EditorSessions {
  constructor(instanceId, origins, now = Date.now) {
    this.instanceId = instanceId
    this.origins = new Set(origins)
    this.now = now
    this.tickets = new Map()
    this.sessions = new Map()
  }
  prune() {
    for (const [key, value] of this.sessions) if (value.expiresAt <= this.now()) this.sessions.delete(key)
    for (const [key, value] of this.tickets) if (value.expiresAt <= this.now()) this.tickets.delete(key)
  }
  issue(parentOrigin) {
    this.prune()
    if (!this.origins.has(parentOrigin)) throw new Error('PARENT_ORIGIN_REJECTED')
    if (this.sessions.size + this.tickets.size >= 32) throw new Error('EDITOR_SESSION_LIMIT')
    const ticket = randomToken()
    this.tickets.set(ticket, { parentOrigin, expiresAt: this.now() + 30_000 })
    return { ticket, expiresAt: this.now() + 30_000 }
  }
  consume(ticket) {
    this.prune()
    const value = this.tickets.get(ticket)
    this.tickets.delete(ticket)
    if (!value) return undefined
    const token = randomToken()
    const session = { token, parentOrigin: value.parentOrigin, expiresAt: this.now() + 30 * 60_000 }
    this.sessions.set(token, session)
    return session
  }
  find(token) { this.prune(); return this.sessions.get(token) }
}

function cookies(header = '') {
  return Object.fromEntries(header.split(';').map(part => part.trim().split('=')).filter(part => part.length === 2))
}
function localHostAllowed(host, port) {
  return host === `127.0.0.1:${port}` || host === `localhost:${port}`
}
module.exports = { EditorSessions, randomToken, equalSecret, cookies, localHostAllowed }
