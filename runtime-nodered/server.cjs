const fs = require('node:fs')
const path = require('node:path')
const http = require('node:http')
const readline = require('node:readline')
const express = require('express')
const RED = require('node-red')
const { EditorSessions, equalSecret, cookies, localHostAllowed } = require('./security.cjs')

// 配置从Java标准输入取得；不接受URL、任意脚本或浏览器传入的环境变量。
const input = readline.createInterface({ input: process.stdin, terminal: false })
input.once('line', async line => {
  input.close()
  try { await start(JSON.parse(line)) } catch (error) {
    console.error(`HOST_START_FAILED ${String(error.code || error.message).slice(0, 160)}`)
    process.exit(1)
  }
})

async function start(config) {
  const { port, instanceId, userDir, controlToken, credentialSecret, flowKey, allowedOrigins } = config
  if (!Number.isInteger(port) || port < 1024 || port > 65535 || !path.isAbsolute(userDir)
      || !/^[a-f0-9-]{36}$/.test(instanceId) || ![controlToken, credentialSecret, flowKey].every(x => typeof x === 'string' && x.length >= 32)
      || !Array.isArray(allowedOrigins) || !allowedOrigins.length) throw new Error('INVALID_HOST_CONFIGURATION')
  const sessions = new EditorSessions(instanceId, allowedOrigins)
  const app = express(), server = http.createServer(app)
  const cookieName = `thnr_${port}`
  let ready = false, stopping = false
  app.disable('x-powered-by')
  const sessionFor = req => sessions.find(cookies(req.headers.cookie)[cookieName])
  const ownOrigin = req => `http://${req.headers.host}`
  function editorAccess(req) {
    const session = sessionFor(req)
    if (!session) return undefined
    const origin = req.headers.origin
    if (origin && origin !== ownOrigin(req)) return undefined
    if (req.headers['sec-fetch-site'] === 'cross-site') return undefined
    return session
  }
  app.use((req, res, next) => {
    res.setHeader('Cache-Control', 'no-store')
    res.setHeader('Referrer-Policy', 'no-referrer')
    res.setHeader('X-Content-Type-Options', 'nosniff')
    if (!['127.0.0.1', '::ffff:127.0.0.1'].includes(req.socket.remoteAddress)
        || !localHostAllowed(req.headers.host, port)) return res.status(403).json({ code: 'LOCAL_REQUEST_REQUIRED' })
    if (req.method === 'OPTIONS') return res.status(403).end()
    next()
  })
  app.use('/internal', (req, res, next) => {
    if (req.headers.origin || !equalSecret(req.headers['x-toolhelper-control'], controlToken)) return res.status(403).end()
    next()
  }, express.json({ limit: '8kb' }))
  app.get('/internal/status', (_req, res) => res.json({ instanceId, ready, stopping, port, pid: process.pid }))
  app.post('/internal/session', (req, res) => {
    if (!ready || stopping) return res.status(409).json({ code: 'HOST_NOT_READY' })
    try { res.json(sessions.issue(req.body.parentOrigin)) }
    catch (error) { res.status(403).json({ code: error.message }) }
  })
  async function stop() {
    if (stopping) return
    stopping = true
    ready = false
    try {
      await RED.stop()
      server.close(() => process.exit(0))
      server.closeIdleConnections()
      setTimeout(() => { server.closeAllConnections(); process.exit(0) }, 1000).unref()
    } catch (error) { console.error('HOST_STOP_FAILED'); process.exit(1) }
  }
  app.post('/internal/stop', (_req, res) => { res.json({ stopping: true }); setImmediate(stop) })
  app.get('/bootstrap', (req, res) => {
    if (!ready) return res.status(503).end()
    const session = sessions.consume(req.query.ticket)
    if (!session || new URL(session.parentOrigin).hostname !== req.hostname) return res.status(401).end()
    res.cookie(cookieName, session.token, { httpOnly: true, sameSite: 'strict', path: '/editor', maxAge: 30 * 60_000 })
    res.setHeader('Content-Security-Policy', `default-src 'none'; frame-ancestors ${session.parentOrigin}`)
    // 单次票据立即消费；独立编辑器token不等同于Java token，桥接就绪后清除URL中的token。
    res.redirect(303, `/editor/?access_token=${encodeURIComponent(session.token)}`)
  })
  app.use('/editor', (req, res, next) => {
    const session = editorAccess(req)
    if (!session) return res.status(401).send('编辑器会话已过期，请返回ToolHelper重新连接。')
    res.setHeader('Content-Security-Policy', `frame-ancestors ${session.parentOrigin}`)
    next()
  })
  app.get('/editor/toolhelper-context', (req, res) => {
    const session = sessionFor(req)
    res.json({ instanceId, parentOrigin: session.parentOrigin, bridgeVersion: 1, expiresAt: session.expiresAt })
  })
  app.get('/editor/toolhelper-bridge.js', (_req, res) => res.sendFile(path.join(__dirname, 'public/bridge.js')))
  app.get('/editor/toolhelper.css', (_req, res) => res.sendFile(path.join(__dirname, 'public/theme.css')))
  const settings = {
    userDir, flowFile: 'flows.json', credentialSecret,
    httpAdminRoot: '/editor', httpNodeRoot: '/http',
    adminAuth: { type: 'credentials', users: [], authenticate: () => Promise.resolve(null),
      tokens: token => Promise.resolve(sessions.find(token) ? { username: 'toolhelper', permissions: '*' } : null) },
    externalModules: { autoInstall: false,
      palette: { allowInstall: false, allowUpdate: false, allowUpload: false }, modules: { allowInstall: false } },
    functionExternalModules: false,
    telemetry: { enabled: false, updateNotification: false },
    logging: { console: { level: 'info', metrics: false, audit: false } },
    editorTheme: { page: { title: 'ToolHelper 编排工作台', css: path.join(__dirname, 'public/theme.css'),
      scripts: [path.join(__dirname, 'public/bridge.js')] },
      header: { title: 'ToolHelper' }, tours: false,
      projects: { enabled: false }, multiplayer: { enabled: false },
      menu: { 'menu-item-help': false, 'menu-item-node-red-version': false } },
    diagnostics: { enabled: false, ui: false },
    runtimeState: { enabled: false, ui: false },
    debugMaxLength: 1000
  }
  RED.init(server, settings)
  app.use('/editor', RED.httpAdmin)
  // 嵌入模式的httpNodeAuth不生效，必须由宿主在HTTP In前挂载独立认证。
  app.use('/http', (req, res, next) => {
    if (!equalSecret(req.headers['x-toolhelper-flow-key'], flowKey)) return res.status(401).json({ code: 'FLOW_AUTH_REQUIRED' })
    next()
  }, RED.httpNode)
  app.use((_req, res) => res.status(404).end())
  server.prependListener('upgrade', (req, socket) => {
    if (!localHostAllowed(req.headers.host, port) || !req.url.startsWith('/editor/') || !editorAccess(req)) {
      socket.write('HTTP/1.1 401 Unauthorized\r\nConnection: close\r\n\r\n'); socket.destroy()
    } else {
      // 已建立的WebSocket不会再次经过HTTP认证；到期必须主动关闭。
      const timeout = setTimeout(() => socket.destroy(), Math.max(1, sessionFor(req).expiresAt - Date.now()))
      timeout.unref()
      socket.once('close', () => clearTimeout(timeout))
    }
  })
  await new Promise((resolve, reject) => { server.once('error', reject); server.listen(port, '127.0.0.1', resolve) })
  try { await RED.start(); ready = true; console.log('TOOLHELPER_HOST_READY') }
  catch (error) { server.close(); throw error }
  process.once('SIGTERM', stop)
  process.once('SIGINT', stop)
}
