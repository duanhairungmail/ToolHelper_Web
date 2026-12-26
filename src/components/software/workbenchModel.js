export const permissionCommand = 'chmod +x -R /data/usershare/firestation'
export const taskStatus = {
  RUNNING:'执行中', FAILED:'失败', CANCELLED:'已取消', PARTIAL:'部分变更，需复查',
  UNKNOWN_REMOTE_STATE:'远端状态未知，请人工复查', SUCCEEDED:'已完成'
}

// 只根据已收到的阶段日志标记进度。传输字节不代表后续安装步骤已完成。
export function flowIndex(job) {
  const stages = job.operation === 'install'
    ? [/^已确认计划/, /^准备专用/, /^(传输安装包|核对远端|核实权限|解压安装包)/,
       /^设置目录可执行权限/, /^(生成安装配置|安装数据库)/, /^验证服务/]
    : [/^(已确认计划|准备专用|核实权限)/, /^停止业务/, /^复核进程/, /^(创建独立|检查备份)/,
       /^停服复查/, /^核对移除/]
  for (const line of [...job.logs].reverse()) {
    const index = stages.findIndex(pattern => pattern.test(line))
    if (index >= 0) return index
  }
  return 0
}

export function environmentRows(connection, target, report, pkg, prepared, catalog) {
  const facts = report?.facts
  const system = connection?.system
  const known = !!facts
  const waiting = connection ? '待检测' : '离线'
  const status = (pass, ok='通过') => !known ? waiting : pass ? ok : '需处理'
  const installed = facts?.directory === 'present'
  const ports = facts ? Object.entries(facts.ports) : []
  const expected = installed ? 'yes' : 'no'
  const needed = pkg && pkg.size + pkg.expanded + pkg.database
  const free = report?.availableKiB
  const space = free == null ? '未知' : (free / 1048576).toFixed(2)+' GiB 可用'
  const registered = installed && catalog?.entries.some(row => row.version === facts.version && row.sha256 === facts.receipt)
  return [
    ['系统与架构', system ? [system.os, system.version, system.arch].filter(Boolean).join(' · ') : '等待连接',
      !connection ? waiting : system?.os?.toLowerCase()==='kylin' && system.arch==='x86_64' ? '通过' : '需处理'],
    ['SSH 与 sudo', target+(connection?' · sudo 在执行时验证':''), !connection ? waiting : /^[1-9]\d*$/.test(system?.uid) ? '已连接':'需处理'],
    ['数据盘空间', known ? space+(needed && !installed ? ' · 包与解压至少需要 '+(needed/2**30).toFixed(2)+' GiB':'') : '/data/usershare',
      status(free != null && (installed || !needed || free*1024 >= needed),'预览时复核')],
    ['目录权限', known ? report.items['共享目录写权限']+' · '+report.items['挂载限制'] : '/data/usershare',status(facts?.writable && facts.executable)],
    ['软件安装状态', report?.items['安装目录'] || '尚未检查',
      status(installed || (facts?.directory==='absent' && !facts.serviceConflict && facts.receipt==='none'),installed?'待核实归属':'未安装')],
    ['运行依赖', !known ? '命令可用性' : facts.missing.length ? '缺少 '+facts.missing.join('、') : '所需命令已找到',status(!facts?.missing.length)],
    ['服务端口', ports.map(([p])=>p+' '+report.items['TCP '+p]).join(' · ') || '5432 / 1883 / 8088',
      status(ports.length===3 && ports.every(([,value])=>value===expected),installed?'待核实归属':'通过')],
    ['版本适配清单', (catalog ? 'R'+catalog.revision+' · ' : '')+(installed ? '已装版本 '+(facts.version || '未知') : pkg?.version || '未选择安装包'),
      installed ? !catalog ? '待核对' : registered ? '样本匹配' : '需处理' : pkg?.verdict.status || '待选包'],
    ['root 密码准备', prepared || '等待现场确认或本次设置', prepared ? '已完成':'未确认']
  ]
}

export function verificationStatus(key, value) {
  if (!value) return '待验证'
  if (key==='station_client') return '待人工确认'
  if (key==='beam.smp') return value==='可见同名进程' ? '待核实归属' : '需复查'
  if (key==='emqx 服务') return '参考项'
  if (key.endsWith(' 自启动')) return value==='enabled' ? '已启用' : '需复查'
  if (key.endsWith(' 服务')) return value==='active' ? '运行中' : '需复查'
  if (key.startsWith('TCP ')) return value.startsWith('监听中') ? '待核实归属' : '需复查'
  return value.startsWith('存在') ? '待核实归属' : '需复查'
}
