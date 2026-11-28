// 独立真实引擎夹具，不连接生产设备；只部署本机HTTP与Debug流程。
const { test } = require('node:test')
const assert = require('node:assert/strict')
const { spawn } = require('node:child_process')
const { createRequire } = require('node:module')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const net = require('node:net')
const { mqttFixture } = require('./mqtt-fixture.cjs')

test('真实宿主：认证、WebSocket、节点加载、部署冲突、HTTP/MQTT/Modbus与正常停止', { timeout: 90_000 }, async () => {
  const host = path.resolve(process.env.NODERED_TEST_HOST || '')
  assert.ok(host.endsWith('server.cjs'), '必须指定独立构建宿主NODERED_TEST_HOST')
  const WebSocket = createRequire(host)('ws')
  const listener = net.createServer()
  await new Promise(resolve => listener.listen(0, '127.0.0.1', resolve))
  const port = listener.address().port
  await new Promise(resolve => listener.close(resolve))
  const userDir = path.resolve('.runtime/nodered-tests', crypto.randomUUID())
  await fs.mkdir(userDir, { recursive: true })
  const controlToken = crypto.randomBytes(32).toString('hex')
  const flowKey = crypto.randomBytes(32).toString('hex')
  const origin = 'http://127.0.0.1:5173'
  const instanceId = crypto.randomUUID()
  const child = spawn(process.execPath, [host], { stdio: ['pipe', 'pipe', 'pipe'], cwd: path.dirname(host) })
  let output = ''
  child.stdout.on('data', bytes => { output = (output + bytes).slice(-16_000) })
  child.stderr.on('data', bytes => { output = (output + bytes).slice(-16_000) })
  child.stdin.end(JSON.stringify({ port, instanceId, userDir, controlToken, flowKey, credentialSecret: crypto.randomBytes(32).toString('hex'), allowedOrigins: [origin] }) + '\n')
  const base = `http://127.0.0.1:${port}`
  const sockets = new Set()
  let modbusRequests = 0
  // 独立MBAP帧夹具验证扩展节点确实收发，不以加载成功代替协议验证。
  const modbus = net.createServer(socket => {
    sockets.add(socket); socket.once('close', () => sockets.delete(socket))
    let pending = Buffer.alloc(0)
    socket.on('data', bytes => {
      pending = Buffer.concat([pending, bytes])
      while (pending.length >= 7 && pending.length >= 6 + pending.readUInt16BE(4)) {
        const length = 6 + pending.readUInt16BE(4), frame = pending.subarray(0, length)
        pending = pending.subarray(length)
        assert.equal(frame[7], 3); assert.equal(frame.readUInt16BE(8), 0); assert.equal(frame.readUInt16BE(10), 1)
        modbusRequests++
        const response = Buffer.from([0, 0, 0, 0, 0, 5, 1, 3, 2, 0x10, 0x92])
        frame.copy(response, 0, 0, 2); socket.write(response)
      }
    })
  })
  await new Promise(resolve => modbus.listen(0, '127.0.0.1', resolve))
  const mqtt = await mqttFixture()
  const control = (endpoint, data) => fetch(base + '/internal/' + endpoint, {
    headers: { 'X-ToolHelper-Control': controlToken, 'Content-Type': 'application/json' },
    ...(data === undefined ? {} : { method: 'POST', body: JSON.stringify(data) })
  })
  try {
    let ready = false
    for (let i = 0; i < 200; i++) {
      if (child.exitCode !== null) throw new Error('引擎提前退出: ' + output)
      try { const health = await (await control('status')).json(); ready = health.ready; assert.equal(health.instanceId, instanceId) } catch {}
      if (ready) break
      await new Promise(resolve => setTimeout(resolve, 150))
    }
    assert.ok(ready, output)
    assert.equal((await fetch(base + '/editor/')).status, 401)
    assert.equal((await fetch(base + '/internal/status')).status, 403)
    assert.equal((await control('session', { parentOrigin: 'https://evil.example' })).status, 403)
    const ticket = await (await control('session', { parentOrigin: origin })).json()
    const bootstrap = await fetch(base + '/bootstrap?ticket=' + ticket.ticket, { redirect: 'manual' })
    assert.equal(bootstrap.status, 303)
    assert.equal((await fetch(base + '/bootstrap?ticket=' + ticket.ticket, { redirect: 'manual' })).status, 401)
    const cookie = bootstrap.headers.get('set-cookie').split(';')[0]
    const token = new URL(bootstrap.headers.get('location'), base).searchParams.get('access_token')
    const auth = { Cookie: cookie, Authorization: 'Bearer ' + token, 'Node-RED-API-Version': 'v2' }
    const html = await (await fetch(base + '/editor/', { headers: { Cookie: cookie } })).text()
    assert.match(html.replaceAll("&#x2F;", "/"), /theme\/scripts\/bridge.js/)
    assert.equal((await fetch(base + '/editor/flows', { headers: { Cookie: cookie } })).status, 401)
    assert.equal((await fetch(base + '/editor/flows', { headers: { ...auth, Origin: 'https://evil.example' } })).status, 401)
    const nodesResponse = await fetch(base + '/editor/nodes', { headers: { ...auth, Accept: 'application/json' } })
    assert.equal(nodesResponse.status, 200)
    const nodes = await nodesResponse.json()
    assert.ok(nodes.some(module => module.module === 'node-red-node-serialport' && module.enabled), '串口节点应实际注册：' + JSON.stringify(nodes).slice(-5000) + output)
    assert.ok(nodes.some(module => module.module === 'node-red-contrib-modbus' && module.enabled), 'Modbus节点应实际注册：' + output)
    await new Promise((resolve, reject) => {
      const ws = new WebSocket(`ws://127.0.0.1:${port}/editor/comms`, { headers: { Cookie: cookie, Origin: base } })
      const timeout = setTimeout(() => { ws.terminate(); reject(new Error('WS认证超时')) }, 5000)
      ws.once('open', () => ws.send(JSON.stringify({ auth: token })))
      ws.on('message', bytes => { const result = JSON.parse(bytes); if (result.auth) { clearTimeout(timeout); ws.close(); result.auth === 'ok' ? resolve() : reject(new Error('WS拒绝认证')) } })
      ws.once('error', reject)
    })
    await new Promise((resolve, reject) => {
      const ws = new WebSocket(`ws://127.0.0.1:${port}/editor/comms`, { headers: { Origin: base } })
      ws.once('unexpected-response', (_req, res) => { res.resume(); ws.terminate(); assert.equal(res.statusCode, 401); resolve() })
      ws.once('open', () => { ws.close(); reject(new Error('未认证WS竟然打开')) })
      ws.on('error', () => {})
    })
    const initial = await (await fetch(base + '/editor/flows', { headers: auth })).json()
    const flows = [{ id: 'p0tab', type: 'tab', label: '隔离验收' },
      { id: 'p0http', type: 'http in', z: 'p0tab', name: '', url: '/p0', method: 'get', wires: [['p0text']] },
      { id: 'p0text', type: 'template', z: 'p0tab', field: 'payload', fieldType: 'msg', format: 'handlebars', syntax: 'plain', template: 'P0_OK', wires: [['p0out']] },
      { id: 'p0out', type: 'http response', z: 'p0tab', statusCode: '', headers: {}, wires: [] },
      { id: 'p0mbclient', type: 'modbus-client', name: '隔离Modbus夹具', clienttype: 'tcp', tcpHost: '127.0.0.1', tcpPort: String(modbus.address().port), tcpType: 'DEFAULT',
        unit_id: '1', bufferCommands: true, commandDelay: 1, clientTimeout: 1000, reconnectOnTimeout: true, reconnectTimeout: 1000, parallelUnitIdsAllowed: true },
      { id: 'p0mbread', type: 'modbus-read', z: 'p0tab', name: '隔离寄存器读取', unitid: '1', dataType: 'HoldingRegister', adr: '0', quantity: '1',
        rate: '1', rateUnit: 's', delayOnStart: false, server: 'p0mbclient', wires: [['p0mbstore'], []] },
      { id: 'p0mbstore', type: 'change', z: 'p0tab', rules: [{ t: 'set', p: 'p0modbus', pt: 'global', to: 'payload', tot: 'msg' }], wires: [] },
      { id: 'p0mbhttp', type: 'http in', z: 'p0tab', url: '/p0modbus', method: 'get', wires: [['p0mbresult']] },
      { id: 'p0mbresult', type: 'function', z: 'p0tab', func: 'msg.payload=global.get("p0modbus")||[];return msg;', outputs: 1, wires: [['p0out']] },
      { id: 'p0mqttbroker', type: 'mqtt-broker', name: '回环MQTT夹具', broker: '127.0.0.1', port: String(mqtt.port), clientid: 'phase15-fixture',
        autoConnect: true, usetls: false, protocolVersion: '4', keepalive: '30', cleansession: true },
      { id: 'p0mqttin', type: 'mqtt in', z: 'p0tab', topic: 'phase15/acceptance', qos: '0', datatype: 'utf8', broker: 'p0mqttbroker', wires: [['p0mqttstore']] },
      { id: 'p0mqttstore', type: 'change', z: 'p0tab', rules: [{ t: 'set', p: 'p0mqtt', pt: 'global', to: 'payload', tot: 'msg' }], wires: [] },
      { id: 'p0mqttsend', type: 'http in', z: 'p0tab', url: '/p0mqttsend', method: 'get', wires: [['p0mqtttext']] },
      { id: 'p0mqtttext', type: 'template', z: 'p0tab', field: 'payload', fieldType: 'msg', format: 'handlebars', syntax: 'plain', template: 'MQTT_OK', wires: [['p0mqttout', 'p0out']] },
      { id: 'p0mqttout', type: 'mqtt out', z: 'p0tab', topic: 'phase15/acceptance', qos: '0', retain: 'false', broker: 'p0mqttbroker', wires: [] },
      { id: 'p0mqttget', type: 'http in', z: 'p0tab', url: '/p0mqttresult', method: 'get', wires: [['p0mqttresult']] },
      { id: 'p0mqttresult', type: 'function', z: 'p0tab', func: 'msg.payload=global.get("p0mqtt")||"WAITING";return msg;', outputs: 1, wires: [['p0out']] }]
    const deploy = body => fetch(base + '/editor/flows', { method: 'POST', headers: { ...auth, 'Content-Type': 'application/json' }, body: JSON.stringify(body) })
    const deployed = await deploy({ rev: initial.rev, flows })
    assert.equal(deployed.status, 200, await deployed.text())
    assert.equal((await deploy({ rev: 'stale-revision', flows: [] })).status, 409)
    assert.equal((await fetch(base + '/http/p0')).status, 401)
    const probe = await fetch(base + '/http/p0', { headers: { 'X-ToolHelper-Flow-Key': flowKey } })
    assert.equal(probe.status, 200)
    assert.equal(await probe.text(), 'P0_OK')
    let register
    for (let count = 0; count < 60; count++) {
      register = await (await fetch(base + '/http/p0modbus', { headers: { 'X-ToolHelper-Flow-Key': flowKey } })).json()
      if (register[0] === 4242) break
      await new Promise(resolve => setTimeout(resolve, 150))
    }
    assert.ok(modbusRequests > 0, '扩展节点应发送真实Modbus TCP请求')
    assert.deepEqual(register, [4242], output)
    for (let count = 0; count < 60 && mqtt.subscriptions === 0; count++) await new Promise(resolve => setTimeout(resolve, 150))
    assert.ok(mqtt.subscriptions > 0, 'MQTT In应实际订阅')
    await fetch(base + '/http/p0mqttsend', { headers: { 'X-ToolHelper-Flow-Key': flowKey } })
    let mqttResult
    for (let count = 0; count < 60; count++) {
      mqttResult = await (await fetch(base + '/http/p0mqttresult', { headers: { 'X-ToolHelper-Flow-Key': flowKey } })).text()
      if (mqttResult === 'MQTT_OK') break
      await new Promise(resolve => setTimeout(resolve, 150))
    }
    assert.equal(mqttResult, 'MQTT_OK', output); mqtt.verify()
    await control('stop', {})
    await new Promise((resolve, reject) => { const timer = setTimeout(() => reject(new Error('正常停止超时')), 15_000); child.once('exit', code => { clearTimeout(timer); code === 0 ? resolve() : reject(new Error(output)) }) })
    assert.ok((await fs.readFile(path.join(userDir, 'flows.json'), 'utf8')).includes('隔离验收'))
  } finally {
    if (child.exitCode === null) child.kill()
    for (const socket of sockets) socket.destroy()
    modbus.close()
    mqtt.close()
  }
})



