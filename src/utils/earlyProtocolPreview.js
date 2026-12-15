import { rtuFrameHex } from './earlyModbusFrame.js'

export const tabs = {
  input: { name: '输入寄存器', count: 63, fc: 4, key: 'inputRegisters' },
  holding: { name: '保持寄存器', count: 39, fc: 3, key: 'holdingRegisters' },
  coils: { name: '线圈', count: 10, fc: 1, key: 'coils' }
}
export const states = {
  all: ['全部设备', 'grid'], normal: ['正常', 'ok'], alarm: ['报警', 'pulse'], fault: ['故障', 'fail']
}
export function status(device) {
  const [, fault, level, abnormal] = device.inputRegisters
  return level > 0 ? 'alarm' : fault || abnormal ? 'fault' : 'normal'
}

// 预览始终取草稿。寄存器按高字节在前排列，线圈按低位优先打包，CRC 使用项目算法。
export function previewFrame(device, tab, start, count) {
  const { fc, key } = tabs[tab]
  if (!Number.isInteger(start) || start < 1 || !Number.isInteger(count) || count < 1) return null
  const values = device[key].slice(start - 1, start - 1 + count)
  if (values.length !== count || (fc !== 1 && values.some(v => !Number.isInteger(v) || v < 0 || v > 65535))) return null
  const data = fc === 1 ? Array(Math.ceil(count / 8)).fill(0) : values.flatMap(v => [v >> 8, v & 255])
  if (fc === 1) values.forEach((value, i) => { if (value) data[i >> 3] |= 1 << (i % 8) })
  return {
    query: rtuFrameHex([device.address, fc, 0, start, 0, count]),
    response: rtuFrameHex([device.address, fc, data.length, ...data])
  }
}
