export const operations = { VERIFY: '验证接口', DEVICE_IDS: '读取设备 ID', MQTT_TOPICS: '读取 MQTT 主题' }

// 业务结论由 Java 解析，不能从 HTTP 状态码推断。未发起请求的记录不参与耗时统计。
const outcomes = {
  BUSINESS_OK: ['ok', '业务成功'],
  HTTP_OK: ['http', '仅 HTTP 成功'],
  SKIPPED: ['skipped', '未执行'],
  BUSINESS_ERROR: ['fail', '业务错误'],
  HTTP_ERROR: ['fail', 'HTTP 错误'],
  INVALID_RESPONSE: ['fail', '响应格式异常'],
  AUTH_REQUIRED: ['fail', '登录或权限失效'],
  TIMEOUT: ['fail', '超时'],
  NETWORK_ERROR: ['fail', '网络或读取错误']
}

export function validationSummary(results = []) {
  const counts = { all: results.length, ok: 0, http: 0, fail: 0, skipped: 0 }
  let total = 0, peak = 0
  const rows = results.map(row => {
    const [state, label] = outcomes[row.outcome] ?? ['fail', '未知结果']
    counts[state]++
    if (state !== 'skipped') {
      total += row.elapsedMs
      peak = Math.max(peak, row.elapsedMs)
    }
    return { ...row, state, label, duration: state === 'skipped' ? '—' : row.elapsedMs + ' ms' }
  })
  const measured = rows.length - counts.skipped
  return { rows, counts, peak, average: measured ? Math.round(total / measured) : null }
}
