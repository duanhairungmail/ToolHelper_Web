// 只按 Java 返回的复测结论分组；404、超时、未执行及缺失结论均不能显示为已拦截。
export const druidStates = {
  exposed: { label: '仍有暴露', tone: 'danger', icon: 'alert' },
  blocked: { label: '本次已拦截', tone: 'success', icon: 'shield' },
  unknown: { label: '无法判断', tone: 'warning', icon: 'info' }
}

export function druidState(retest) {
  if (['DATA_EXPOSED', 'PAGE_EXPOSED'].includes(retest?.status)) return 'exposed'
  return retest?.status === 'BLOCKED' ? 'blocked' : 'unknown'
}

export function countDruidStates(items) {
  return items.reduce((counts, item) => {
    counts[druidState(item.retest)]++
    return counts
  }, { exposed: 0, blocked: 0, unknown: 0 })
}

const ruleNames = {
  INDEX: '监控首页', BASIC: '基础运行信息', DATASOURCE: '数据源信息', SQL: 'SQL 监控',
  WEBSESSION: 'Session 监控', WEBURI: 'URI 监控', WEBAPP: 'Web 应用监控', SPRING: 'Spring 监控',
  SQL_PAGE: 'SQL 监控页面', SESSION_PAGE: 'Session 监控页面', URI_PAGE: 'URI 监控页面',
  APP_PAGE: 'Web 应用页面', SPRING_PAGE: 'Spring 监控页面'
}
export const druidRuleName = evidence => ruleNames[evidence.ruleId] || evidence.path
export const druidElapsed = milliseconds => Number.isFinite(milliseconds) ? `${(milliseconds / 1000).toFixed(1)} s` : '—'
