export const macStates = {
  all: { label: '全部设备', icon: 'grid' },
  ok: { label: '已映射', icon: 'ok' },
  cached: { label: '缓存映射', icon: 'clock' },
  fail: { label: '查询异常', icon: 'fail' },
  idle: { label: '未查询', icon: 'skipped' },
  history: { label: '历史记录', icon: 'clock' }
}

export const macFields = [
  ['deviceName', '设备名称'], ['ipAddress', 'IP 地址'], ['stationName', '站名'],
  ['deviceModel', '设备型号'], ['serialNumber', '设备序列号'], ['location', '安装位置']
]

const outcomes = {
  MAPPING_FOUND: ['ok', '已映射'],
  CACHED_MAPPING: ['cached', '缓存映射'],
  QUERY_TIMEOUT: ['fail', '查询超时'],
  QUERY_CANCELLED: ['idle', '已取消'],
  SKIPPED: ['idle', '已跳过'],
  INVALID_IPV4: ['fail', 'IP 无效'],
  NO_NEIGHBOR: ['fail', '无映射']
}

// 历史观察可以在详情中核对，但不计入新查询的成功数。
export function describeMapping(result, observation, querying) {
  if (querying) return { state: 'idle', label: '查询中' }
  if (!result) {
    if (!observation) return { state: 'idle', label: '未查询' }
    return { state: 'history', label: observation.status === 'CACHED_MAPPING' ? '历史缓存' : '历史映射' }
  }
  const [state, label] = outcomes[result.status] || ['fail', '查询失败']
  return { state, label }
}

// 尾号只有在所有地址有效且前三段相同时才可读，其余情况使用稳定的台账序号。
export function addressPrefix(rows) {
  if (!rows.length) return ''
  const prefix = rows[0].ipAddress.trim().split('.').slice(0, 3).join('.') + '.'
  for (const row of rows) {
    const ip = row.ipAddress.trim()
    const parts = ip.split('.')
    if (!ip.startsWith(prefix) || parts.length !== 4 ||
        parts.some(part => !/^(0|[1-9]\d{0,2})$/.test(part) || Number(part) > 255)) return ''
  }
  return prefix + '*'
}
