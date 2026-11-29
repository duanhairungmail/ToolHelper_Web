import { rtuFrameHex } from './earlyModbusFrame.js'
export const IO_PROFILE = 'firesys-io-legacy-v1'
export const IO_DOWN = 'firetopic/__alarmSendTopicKey/down'
export const IO_UP = 'firetopic/__alarmSendTopicKey/up'
export function ioPayload(io) {
  if (io.address !== 254 || io.compatibilityProfile !== IO_PROFILE || io.model !== 'JY-DAM0404') throw new Error('I/O 兼容地址固定为 254/FE')
  for (const values of [io.inputs, io.outputs]) if (!Array.isArray(values) || values.length !== 4 || values.some(v => typeof v !== 'boolean')) throw new Error('I/O 需要四个布尔状态')
  return { id: io.id, gatewayKey: io.gatewayKey, model: io.model, compatibilityProfile: io.compatibilityProfile, address: 254, inputs: [...io.inputs], outputs: [...io.outputs] }
}
export function ioPreview(io, mode = 'outputs', channel = 0, on = true) {
  ioPayload(io)
  const mask = values => values.reduce((bits, v, i) => bits | (v ? 1 << i : 0), 0)
  if (mode === 'single') {
    const request = rtuFrameHex([254, 5, 0, channel, on ? 255 : 0, 0])
    return { label: '单路输出控制 · FE · FC 05', request, response: request }
  }
  if (mode === 'allOn' || mode === 'allOff') return { label: '四路输出控制 · FE · FC 0F', request: rtuFrameHex([254, 15, 0, 0, 0, 4, 1, mode === 'allOn' ? 255 : 0]), response: rtuFrameHex([254, 15, 0, 0, 0, 4]) }
  const inputs = mode === 'inputs', fc = inputs ? 2 : 1
  return { label: inputs ? '读取四路输入 · FE · FC 02' : '读取四路输出 · FE · FC 01', request: rtuFrameHex([254, fc, 0, 0, 0, 4]), response: rtuFrameHex([254, fc, 1, mask(inputs ? io.inputs : io.outputs)]) }
}
