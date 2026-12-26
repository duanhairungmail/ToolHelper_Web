import test from 'node:test'
import assert from 'node:assert/strict'
import { createSoftwareApi } from '../src/api/software.js'
import { createNavigation, groups, searchTools } from '../src/stores/navigation.js'
import { packageError, matchPackage, compareCatalog } from '../src/components/software/packageModel.js'
import { environmentRows, flowIndex, permissionCommand, verificationStatus } from '../src/components/software/workbenchModel.js'

test('改密绑定独立确认请求，凭据仅进入请求体，会话失效不重试', async () => {
  const calls = []
  const api = createSoftwareApi(async (path, options) => {
    if (path.endsWith('/session')) return { data: { token: 'token' } }
    calls.push({ path, ...options })
    if (path.endsWith('/prepare')) return { data: { id: 'ticket' } }
    throw Object.assign(new Error('expired'), { status: 401 })
  })
  const ticket = await api.preparePassword('c')
  const change = { id:ticket.id, connectionId:'c', fingerprint:'key', confirmed:true,
    sudoPassword:'fixture-1', newPassword:'fixture-2', repeatPassword:'fixture-2' }
  await assert.rejects(api.changePassword(change), /expired/)
  assert.deepEqual(calls.map(item=>item.path), ['/api/v1/software/root-password/prepare','/api/v1/software/root-password'])
  assert.ok(calls.every(item=>item.method==='POST' && !JSON.stringify(item.headers).includes('fixture')))
  assert.deepEqual(JSON.parse(calls[1].body), change)
})

test('递归权限是上传与安装之间的独立阶段，失败后保留位置', () => {
  assert.equal(permissionCommand,'chmod +x -R /data/usershare/firestation')
  const job = { operation:'install', logs:['传输安装包','解压安装包并核对新目录'] }
  assert.equal(flowIndex(job),2)
  job.logs.push('设置目录可执行权限：'+permissionCommand,'任务异常')
  assert.equal(flowIndex(job),3)
  job.logs.push('生成安装配置并准备数据库文件')
  assert.equal(flowIndex(job),4)
})

test('参考清单对比区分增删和脚本变化，不修改生效清单', () => {
  const first={version:'one',sha256:'a'.repeat(64),install:'b'.repeat(64),uninstall:'c'.repeat(64)}
  const second={...first,sha256:'d'.repeat(64)}
  const current={revision:1,entries:[first,second]}
  const next={revision:2,entries:[{...first,install:'e'.repeat(64)},{...second,sha256:'f'.repeat(64)}]}
  assert.deepEqual(compareCatalog(current,next).changes.map(row=>row.label),['变更','新增','移除'])
  assert.deepEqual(compareCatalog(current,current).changes,[])
  assert.equal(current.entries[0].install,'b'.repeat(64))
  for(const entries of [[first,first],[null],[{...first,install:'bad'}]])
    assert.throws(()=>compareCatalog(current,{revision:2,entries}))
})

test('环境检测区分离线、容量不足、端口冲突与人工核验', () => {
  assert.equal(environmentRows(null,'未连接',null,null,'',null)[0][2],'离线')
  const host={system:{os:'kylin',arch:'x86_64',uid:'1000'}}
  const report={availableKiB:1,items:{},facts:{missing:[],ports:{8088:'yes',5432:'no',1883:'no'},directory:'absent',receipt:'none'}}
  const pkg={size:2048,expanded:1024,database:1024,verdict:{status:'样本匹配'}}
  const rows=environmentRows(host,'test',report,pkg,'',null)
  for (const name of ['数据盘空间','服务端口']) assert.equal(rows.find(r=>r[0]===name)[2],'需处理')
  assert.equal(rows.at(-1)[2],'未确认')
  assert.equal(verificationStatus('station_client','可见同名进程'),'待人工确认')
  assert.equal(verificationStatus('TCP 8088','监听中，归属未核实'),'待核实归属')
})


test('软件接口只重试只读查询，计划请求遇到会话失效不重放', async () => {
  let sessions = 0, reads = 0, writes = 0
  const unauthorized = Object.assign(new Error('expired'), { status: 401 })
  const api = createSoftwareApi(async (path, options) => {
    if (path.endsWith('/session')) return { data: { token: String(++sessions) } }
    assert.equal(options.headers['X-ToolHelper-Session'], String(sessions))
    if (options.method === 'GET') {
      if (++reads === 1) throw unauthorized
      return { data: [] }
    }
    writes++
    throw unauthorized
  })
  assert.deepEqual(await api.history(), [])
  assert.equal(sessions, 2)
  await assert.rejects(api.preview({ operation: 'install' }), /expired/)
  assert.equal(writes, 1)
})

test('软件安装与卸载是 MQTT 与安全运维之间的一级目录，子工具可独立搜索和收藏', () => {
  const index = groups.findIndex(group => group.name === '软件安装与卸载')
  assert.equal(groups[index - 1].name, 'MQTT 测试工具')
  assert.equal(groups[index + 1].name, '安全与运维')
  const items = groups[index].items
  assert.deepEqual(items.map(tool => tool.name), ['环境检测', '软件安装', '软件卸载', '安装验证', '操作记录'])
  const navigation = createNavigation(() => ({ getItem: () => null, setItem() {} }))
  for (const tool of items) {
    assert.ok(searchTools(tool.name).includes(tool))
    navigation.visit(tool.id)
    navigation.toggleFavorite(tool.id)
  }
  assert.deepEqual(navigation.recent, items.map(tool => tool.id).reverse())
  assert.ok(items.every(tool => navigation.favorites.includes(tool.id)))
  assert.equal(searchTools('站端 ZIP')[0].id, 'software')
})

test('选择本机文件直接传原始内容，文件名单独编码，不重放上传', async () => {
  const file = new File(['ZIP'], '更新 + 版本.ZIP')
  const controller = new AbortController()
  let requests = 0
  const api = createSoftwareApi(async (path, options) => {
    if (path.endsWith('/session')) return { data: { token: 'local' } }
    requests++
    assert.equal(path, '/api/v1/software/packages/upload')
    assert.equal(options.method, 'PUT')
    assert.equal(options.headers['X-ToolHelper-Session'], 'local')
    assert.equal(options.headers['Content-Type'], 'application/octet-stream')
    assert.equal(decodeURIComponent(options.headers['X-ToolHelper-Filename']), file.name)
    assert.equal(options.signal, controller.signal)
    assert.equal(options.body, file)
    throw Object.assign(new Error('expired'), { status: 401 })
  })
  await assert.rejects(api.upload(file, controller.signal), /expired/)
  assert.equal(requests, 1)
})

test('确认安装只重传包和确认标识，卸载按计划提交，失败均不重放', async () => {
  const file = new File(['zip'], 'new.zip')
  const calls = []
  const api = createSoftwareApi(async (path, options) => {
    if (path.endsWith('/session')) return { data: { token: 'local' } }
    assert.equal(path, '/api/v1/software/executions')
    calls.push(options)
    throw Object.assign(new Error('expired'), { status: 401 })
  })
  const install = { planId:'i', confirmed:true, rootPrepared:true }
  const remove = { planId:'u', confirmed:true, targetIp:'192.0.2.5', irreversible:true }
  await assert.rejects(api.execute(install,file,"test +&"), /expired/)
  await assert.rejects(api.execute(remove,null,"test +&"), /expired/)
  assert.deepEqual(calls.map(item => item.method), ['PUT','POST'])
  for (const call of calls) assert.equal(call.headers['X-ToolHelper-Sudo'], 'test%20%2B%26')
  assert.equal(calls[0].body, file)
  assert.equal(calls[0].headers['X-ToolHelper-Plan'], 'i')
  assert.equal(calls[0].headers['X-ToolHelper-Prepared'], 'true')
  assert.equal(calls[0].headers['X-ToolHelper-Confirmed'], 'true')
  assert.deepEqual(JSON.parse(calls[1].body), remove)
})

test('只有 Java 完整识别并匹配的结果可选用', () => {
  const job = { id: 'server-id', status: 'SUCCEEDED', result: {}, match: '样本匹配' }
  assert.ok(matchPackage(job).matched)
  for (const change of [{ match: '校验不符' }, { match: '待适配' }, { result: null },
    { status: 'FAILED' }, { status: 'CANCELLED' }, { id: null }]) {
    assert.ok(!matchPackage({ ...job, ...change }).matched)
  }
})

test('文件大小与格式预检允许最大 2 GiB，内容交给 Java 校验', () => {
  const file = { name: '文件.ZIP', size: 2 ** 31 }
  assert.equal(packageError(file), '')
  assert.match(packageError({ ...file, size: 0 }), /空/)
  assert.match(packageError({ ...file, size: file.size + 1 }), /2 GiB/)
  assert.match(packageError({ ...file, name: 'test.tar' }), /ZIP/)
})
