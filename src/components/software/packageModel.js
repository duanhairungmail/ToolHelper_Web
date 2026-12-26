export const sizeText = pkg => (pkg.size/1048576).toFixed(2)+' MiB'
export const shortDigest = digest => digest ? digest.slice(0,12)+'…'+digest.slice(-10) : '未计算'

// 在浏览器内对比正式服务的参考清单，预览结果不能替代服务端的包检查或授权。
export function compareCatalog(current, candidate) {
  if (!Number.isSafeInteger(candidate?.revision) || candidate.revision<1 || !Array.isArray(candidate.entries))
    throw new Error('请选用含 revision 和 entries 的正式参考清单。')
  const before = new Map(current.entries.map(entry => [entry.sha256,entry]))
  const seen = new Set(), changes = []
  for (const entry of candidate.entries) {
    if (typeof entry?.version !== 'string' || !/^[A-Za-z0-9._+-]{1,128}$/.test(entry.version) ||
        ![entry.sha256,entry.install,entry.uninstall].every(value => typeof value==='string' && /^[a-f0-9]{64}$/.test(value)) ||
        seen.has(entry.sha256)) throw new Error('版本、安装包或脚本摘要无效，或存在重复记录。')
    seen.add(entry.sha256)
    const old = before.get(entry.sha256)
    if (!old) changes.push({ entry, label:'新增' })
    else if (old.version!==entry.version || old.install!==entry.install || old.uninstall!==entry.uninstall)
      changes.push({ entry, label:'变更' })
  }
  for (const entry of current.entries) if (!seen.has(entry.sha256)) changes.push({ entry, label:'移除' })
  return { revision:candidate.revision, changes }
}

export function packageError(file) {
  if (!file.name.toLowerCase().endsWith('.zip')) return '请选择 ZIP 格式的安装包。'
  if (!file.size) return '安装包为空，请重新选择。'
  if (file.size > 2 * 1024 ** 3) return '安装包超过 2 GiB，请重新选择。'
  return ''
}

export function matchPackage(job) {
  if (job.status !== 'SUCCEEDED' || !job.result || !job.id) {
    return { matched: false, message: job.logs?.at(-1) || '未取得检查结果，请重新选择。' }
  }
  const status = job.match
  switch (status) {
    case '样本匹配': return { status, matched: true }
    case '校验不符': return { status, message: '版本已登记，但安装包内容不符，请核对文件来源。' }
    case '待适配': return { status, message: '当前版本尚未适配，请联系维护人员。' }
    default: return { status: '无法匹配', message: '未取得匹配结果，请检查本机服务后重新选择。' }
  }
}
