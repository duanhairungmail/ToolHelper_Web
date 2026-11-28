const net = require('node:net')
const assert = require('node:assert/strict')

/** 仅用于回环验收的MQTT 3.1.1/QoS0夹具；不作为生产Broker或完整协议实现。 */
async function mqttFixture() {
  const clients = new Map(), errors = []
  let published = 0, subscriptions = 0
  const packet = (header, body) => {
    assert.ok(body.length < 128, '夹具只发送短报文')
    return Buffer.concat([Buffer.from([header, body.length]), body])
  }
  const server = net.createServer(socket => {
    clients.set(socket, new Set())
    let pending = Buffer.alloc(0)
    socket.on('error', error => errors.push(error))
    socket.once('close', () => clients.delete(socket))
    socket.on('data', bytes => {
      try {
        pending = Buffer.concat([pending, bytes])
        assert.ok(pending.length <= 8192, '夹具输入超限')
        while (pending.length >= 2) {
          let size = 0, factor = 1, offset = 1, byte
          do {
            if (offset >= pending.length) return
            assert.ok(offset <= 4, '无效MQTT长度')
            byte = pending[offset++]; size += (byte & 127) * factor; factor *= 128
          } while (byte & 128)
          if (pending.length < offset + size) return
          const type = pending[0] >> 4, flags = pending[0] & 15, body = pending.subarray(offset, offset + size)
          pending = pending.subarray(offset + size)
          if (type === 1) {
            assert.equal(body.readUInt16BE(0), 4); assert.equal(body.toString('utf8', 2, 6), 'MQTT'); assert.equal(body[6], 4)
            socket.write(Buffer.from([0x20, 2, 0, 0]))
          } else if (type === 8) {
            const acknowledgements = []
            for (let index = 2; index < body.length;) {
              const length = body.readUInt16BE(index); index += 2
              const topic = body.toString('utf8', index, index + length); index += length
              assert.equal(body[index++], 0, '仅验收QoS0'); clients.get(socket).add(topic)
              acknowledgements.push(0); subscriptions++
            }
            socket.write(packet(0x90, Buffer.concat([body.subarray(0, 2), Buffer.from(acknowledgements)])))
          } else if (type === 3) {
            assert.equal((flags >> 1) & 3, 0, '仅验收QoS0')
            const length = body.readUInt16BE(0), topic = body.toString('utf8', 2, 2 + length)
            published++
            for (const [client, topics] of clients) if (topics.has(topic)) client.write(packet(0x30, body))
          } else if (type === 12) socket.write(Buffer.from([0xd0, 0]))
          else if (type === 14) socket.end()
          else assert.fail('夹具收到未预期MQTT报文类型 ' + type)
        }
      } catch (error) { errors.push(error); socket.destroy() }
    })
  })
  await new Promise((resolve, reject) => { server.once('error', reject); server.listen(0, '127.0.0.1', resolve) })
  return {
    port: server.address().port,
    get subscriptions() { return subscriptions },
    verify() { assert.deepEqual(errors, []); assert.ok(published > 0); assert.ok(subscriptions > 0) },
    close() { for (const socket of clients.keys()) socket.destroy(); server.close() }
  }
}
module.exports = { mqttFixture }
