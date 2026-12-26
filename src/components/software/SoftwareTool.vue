<script setup>
import {computed,nextTick,onMounted,reactive,ref,watch} from 'vue'
import {softwareApi as api} from '../../api/software.js'
import {useExecution} from './useExecution.js'
import CatalogPanel from './CatalogPanel.vue'
import PasswordPreparation from './PasswordPreparation.vue'
import {environmentRows, verificationStatus, flowIndex, permissionCommand, taskStatus} from './workbenchModel.js'
import Icon from './Icon.vue'
import HostArt from './HostArt.vue'
import PackagePanel from './PackagePanel.vue'
import {sizeText,shortDigest} from './packageModel.js'
import {useConnection} from './useConnection.js'

const props=defineProps({tool:{type:Object,required:true}})
const page=computed(()=>props.tool.id)
const icons={software:'box','software-environment':'scan','software-uninstall':'remove','software-verify':'shield','software-history':'history'}
const modules=['电表','感温电缆','杭州消防主机']
const platforms=['申弘消防系统','南瑞怡和']
const systems=['火灾极早期预警系统','剩余电流预警系统']
const rootDir='/data/usershare/firestation'
const modes=['保留数据卸载','备份后完整卸载','彻底卸载']
const descriptions=['保留数据库、业务配置、附件和 EMQX 数据','备份并验证可恢复性后再删除原件','删除程序和业务数据，无法恢复']
const defaults=()=>({system:0,addons:[],platform:null,mode:0})
const config=reactive(defaults())
const modal=ref(''),dialog=ref(null),prepared=ref(''),passwordBusy=ref(false)
const ready=computed(()=>!!prepared.value)
const detail=ref(null),catalog=ref(null),catalogError=ref('')
const pkg=ref(null),picker=ref(null),platformChoices=ref(null),pendingFile=ref(null)
const logs=ref([]),folded=ref(false),logBox=ref(null)
const titles={connect:'连接管理',pack:'检查安装包',prepare:'现场准备',plan:'确认安装计划',remove:'确认卸载计划',catalog:'版本适配清单',stop:'停止任务',detail:'操作详情',logs:'执行日志',help:'使用说明'}
function record(message,tone='ok'){
  logs.value.push({message,tone,time:new Date().toLocaleTimeString('zh-CN',{hour12:false})})
  if(logs.value.length>100)logs.value.shift()
  nextTick(()=>{if(logBox.value)logBox.value.scrollTop=logBox.value.scrollHeight})
}
const {connection,host,port,username,password,key,busy,error,target,refresh,probe,trust,connect,disconnect}=useConnection(record)
const removing=computed(()=>page.value==='software-uninstall')
const match=computed(()=>pkg.value?.verdict)
const report=ref(null),history=ref([]),plan=ref(null),waiting=ref(false),notice=ref('')
const {sudoPassword,selectedFile,confirmed,irreversible,targetIp,execution,submitting,stopping,pollError,executing,canExecute,poll,submit,stop}=
  useExecution({plan,connection,ready,report,notice,open,record})
const locked=computed(()=>executing.value||waiting.value||passwordBusy.value||busy.value)
const installed=computed(()=>report.value?.facts.directory==='present')
const job=computed(()=>execution.value?.operation===(removing.value?'uninstall':'install')?execution.value:null)
const current=computed(()=>job.value?flowIndex(job.value):removing.value||!report.value?0:1)
const complete=computed(()=>job.value?.status==='SUCCEEDED')
const blocked=computed(()=>job.value?!executing.value&&!complete.value:!!plan.value?.blockers.length)
const transfer=computed(()=>job.value?.size?Math.floor(100*job.value.transferred/job.value.size):0)
async function loadCatalog(){
  catalogError.value=''
  try{catalog.value=await api.catalog()}
  catch(e){catalogError.value=e.message}
}
onMounted(loadCatalog)
function setPreparation(value){
  prepared.value=value
  plan.value=null
  record('root 密码 · '+(value||'撤销确认')+' · '+target.value,'info')
  open('')
}
function preparationFailed(message){
  prepared.value=''
  plan.value=null
  record('root 密码 · '+target.value+' · '+message,'error')
}
const serviceNames={StationClient:'station_client',StationServerService:'java',EMQX:'beam.smp',openGauss:'gaussdb'}
const items=computed(()=>report.value?.items||{})
async function scan(){
  const id=connection.value?.connectionId
  if(!id||waiting.value||executing.value||passwordBusy.value)return
  waiting.value=true
  report.value=null
  notice.value=''
  try{
    const result=await api.scan(id,page.value==='software-verify')
    if(connection.value&&result.connectionId===connection.value.connectionId&&result.fingerprint===connection.value.fingerprint){
      report.value=result
      record('已完成只读检查 · '+target.value,'info')
    }
  }catch(e){notice.value=e.message;record(e.message,'error')}
  finally{waiting.value=false}
}
async function preview(){
  plan.value=null
  notice.value=''
  if(!canPreview.value||locked.value)return
  execution.value=null
  const current=page.value
  const id=connection.value?.connectionId
  const options=removing.value?{operation:'uninstall',meter:false,cable:false,hangzhou:false,mode:['keep','backup','purge'][config.mode]}:{
    operation:'install',inspectionId:pkg.value.inspectionId,system:config.system?'current':'smoke',
    meter:config.addons.includes(0),cable:config.addons.includes(1),hangzhou:config.addons.includes(2),
    uploadServerType:config.platform===null?null:config.platform===platforms[0]?'shenhong':'shenhong_nanrui'
  }
  waiting.value=true
  try{
    const result=await api.preview({...options,connectionId:id})
    if(current!==page.value||id!==connection.value?.connectionId)return
    plan.value=result
    report.value=result.report
    confirmed.value=false
    irreversible.value=false
    targetIp.value=''
    record('服务端预检 · '+result.target+' · '+(result.blockers.join('；')||'预检通过'),'info')
    open(removing.value?'remove':'plan')
  }catch(e){notice.value=e.message;record(e.message,'error')}
  finally{waiting.value=false}
}
watch([page,execution],async ([value])=>{
  if(value!=='software-history')return
  try{history.value=await api.history()}catch(e){notice.value=e.message}
},{immediate:true})
const summary=computed(()=>{
  const values=config.addons.map(i=>modules[i])
  if(config.platform)values.push('上传平台（'+config.platform+'）')
  return values.join('、')||'无'
})
const steps=computed(()=>removing.value?[
  ['卸载范围确认',modes[config.mode]],['停止业务写入','关闭客户端和站端服务'],['停服复查','所有相关进程必须退出'],
  ['数据处理',descriptions[config.mode]],['执行卸载脚本','uninstall.sh · 适配副本'],['卸载验证','复查服务与保留清单']
]:[
  ['环境检测',report.value?'已读取主机快照':connection.value?'预览时自动检查':'请先连接目标主机'],['安装配置','选择安装包及功能模块'],
  ['上传与解压','校验远端摘要与新目录归属'],['设置目录可执行权限',permissionCommand],
  ['执行安装脚本','生成配置、初始化数据库与服务'],['安装验证','检查服务、端口与回执']
])
const checks=computed(()=>environmentRows(connection.value,target.value,report.value,pkg.value,prepared.value,catalog.value))
const tone=value=>['通过','已连接','未安装','已完成','已启用','运行中','样本匹配'].includes(value)?'green':
  ['需处理','需复查','未确认'].includes(value)?'red':'muted'
const system=computed(()=>['os','version','arch'].map(k=>connection.value?.system?.[k]).filter(Boolean).join(' · ')||'待检测')
const verification=[
  ['站端配置','站端配置'],['客户端配置','客户端配置'],['数据库目录','数据库目录'],
  ['openGauss','opengauss 服务'],['数据库端口','TCP 5432'],['EMQX（站端托管）','beam.smp'],['独立 EMQX 服务','emqx 服务'],['MQTT 端口','TCP 1883'],
  ['站端服务','StationServerService 服务'],['站端端口','TCP 8088'],['桌面客户端','station_client'],
  ['数据库自启动','opengauss 自启动'],['站端自启动','StationServerService 自启动']
]
const reason=computed(()=>{
  if(!connection.value)return '请先连接主机'
  if(removing.value)return !installed.value?'请先检测已安装软件':''
  if(installed.value)return '安装目录已存在，禁止覆盖'
  if(!ready.value)return '请先完成 root 密码准备'
  if(!pkg.value)return '请选择本机安装包'
  if(!match.value?.matched)return match.value.message
  return config.platform===''?'请选定一个上传平台':''
})
const canPreview=computed(()=>!reason.value)
function resolveReason(){
  if(!connection.value)return open('connect')
  if(removing.value||installed.value)return scan()
  if(!ready.value)return open('prepare')
  if(!pkg.value||!match.value?.matched)return picker.value.click()
  platformChoices.value?.querySelector('input')?.focus()
}
function resetOutcome(){
  if(!executing.value)execution.value=null
  plan.value=null
}
watch(config,resetOutcome)
function selectFile(event){
  const file=event.target.files[0]
  event.target.value=''
  if(!file)return
  pendingFile.value=file
  open('pack')
}
function open(type){
  if(type==='catalog'&&!catalog.value)loadCatalog()
  if(type!=='pack')pendingFile.value=null
  password.value=''
  sudoPassword.value=''
  modal.value=type
}
watch(modal,async value=>{
  await nextTick()
  if(!dialog.value)return
  if(value){dialog.value.showModal();dialog.value.scrollTop=0}
  else dialog.value.close()
})
watch(()=>connection.value?.connectionId,()=>{
  report.value=null
  plan.value=null
  prepared.value=''
  passwordBusy.value=false
  resetOutcome()
  config.mode=0
  if(['plan','remove','prepare'].includes(modal.value))open('')
})
watch(page,()=>{open('');notice.value='';plan.value=null})
watch([page,connection],([value,c],[previous,old])=>{
  if(c && (value!==previous||c.connectionId!==old?.connectionId) && !report.value &&
      ['software-environment','software-uninstall','software-verify'].includes(value))scan()
})
watch(execution,task=>{
  if(task?.status!=='RUNNING' && modal.value==='stop')open('')
})
function choose(value){
  selectedFile.value=pendingFile.value
  pkg.value=value
  resetOutcome()
  record(value.name+' · '+match.value.status+' · '+shortDigest(value.sha256),match.value.matched?'ok':'info')
  open('')
}
async function copy(){
  try{await navigator.clipboard.writeText(logs.value.map(l=>l.time+' '+l.message).join('\n'));record('已复制日志')}
  catch{open('logs')}
}
</script>

<template>
<div class="software">
  <header>
    <h1 class="top-title"><Icon :name="icons[page]" class="blue" :size="22"/>{{tool.name}}</h1>
    <button class="text-btn" @click="open('help')"><Icon name="help" :size="16"/>使用说明</button>
    <div class="connection"><i :class="{off:!connection}"></i>{{connection?'SSH 已连接':'未连接'}}<code v-if="connection">{{target}}</code></div>
    <button class="control" :disabled="locked" @click="open('connect')"><Icon name="link" :size="16"/>连接管理</button>
  </header>
  <div class="layout">
    <main>
      <div v-if="notice" class="alert" role="alert">{{notice}}</div>
      <div v-if="!connection && page!=='software-history'" class="hint"><Icon name="info"/>尚未连接，主机操作已锁定。<button class="text-btn" :disabled="locked" @click="open('connect')">连接主机</button></div>
      <div v-if="pollError" role="alert" class="hint">{{pollError}}<button class="control" @click="poll(execution?.id)">刷新任务</button></div>
      <div v-if="submitting" role="status" class="hint">正在提交一次性计划，请勿重复提交。</div>
      <div v-else-if="execution && executing" class="hint" role="status">
        <span>{{execution.name}} · {{taskStatus[execution.status]||execution.status}} · {{execution.logs.at(-1)}}
          <small v-if="execution.size && executing">{{sizeText({size:execution.transferred})}} / {{sizeText(execution)}}</small>
        </span>
        <button v-if="executing" class="control" :disabled="stopping" @click="open('stop')">{{stopping?'等待安全停止':'停止后续步骤'}}</button>
      </div>
      <div v-if="report" class="note">只读快照 · {{new Date(report.checkedAt).toLocaleString()}} · 进程和端口信息不能证明服务已停止或业务可用。</div>
      <fieldset v-if="page==='software'||page==='software-uninstall'" class="columns">
        <section class="card">
          <div class="card-title"><Icon :name="removing?'remove':'sliders'" class="blue"/><h2>{{removing?'卸载配置':'安装配置'}}</h2>
            <button v-if="!removing" :disabled="locked" class="text-btn" @click="Object.assign(config,defaults())"><Icon name="reset" :size="15"/>恢复默认</button>
          </div>
          <fieldset v-if="!removing" class="fields" :disabled="locked">
          <div>
            <div class="label-row">安装包<button class="text-btn catalog-link" @click="open('catalog')"><Icon name="list" :size="15"/>版本适配清单 {{catalog?'· R'+catalog.revision:''}}</button></div>
            <div class="package">
              <svg width="37" height="42" viewBox="0 0 38 44" aria-hidden="true">
                <path fill="#ffbc49" d="M6 1h17l11 11v26a4 4 0 0 1-4 4H6a4 4 0 0 1-4-4V5a4 4 0 0 1 4-4"/>
                <path fill="#ffe3a5" d="M23 1v8q0 3 3 3h8"/>
                <path d="M14 1v20m4-17v16" stroke="#aa6414" stroke-width="4" stroke-dasharray="3"/>
                <rect x="11" y="18" width="10" height="8" rx="2" fill="#a96217"/><path stroke="white" stroke-width="2" d="M14 23h4"/>
                <text x="18" y="37" fill="#774006" font-size="10" font-weight="bold" text-anchor="middle">ZIP</text>
              </svg>
              <div v-if="pkg" class="file-info"><strong>{{pkg.name}}</strong><small>{{pkg.version||'版本未知'}} <b>·</b> {{sizeText(pkg)}} <span class="match-label" :class="{invalid:!match.matched}">{{match.status}}</span></small></div>
              <div v-else class="file-info"><strong>选择本机离线安装包</strong><small>选择后自动识别版本并匹配安装包</small></div>
              <input ref="picker" type="file" hidden accept=".zip" aria-label="本机 ZIP 安装包" @change="selectFile"/>
              <button class="control" @click="picker.click()"><Icon name="folder" :size="16"/>{{pkg?'更换':'选择安装包'}}</button>
            </div>
            <div class="path"><Icon name="folder" :size="15"/>安装目录 <code>{{rootDir}}</code></div>
          </div>
          <div>
            <div class="label-row">系统类型</div>
            <div class="systems">
              <button v-for="(system,i) in systems" :key="system" :aria-pressed="config.system===i" :class="{chosen:config.system===i}" @click="config.system!==i&&(config.system=i,config.addons=[],config.platform=null)">
                <span class="system-icon" :class="{electric:i}">
                  <svg v-if="!i" viewBox="0 0 24 24" width="24" height="24" fill="currentColor" aria-hidden="true"><path d="M10 1c6 3 8 8 7 11 2-1 2-3 2-4 6 9-1 15-7 15S0 17 6 9c0 2 1 3 2 3-2-5 4-6 2-11Z"/><path fill="#ffda90" d="M12 12c6 5 4 10 0 10-5-1-4-5-2-7 0 2 3 0 2-3Z"/></svg>
                  <svg v-else width="23" height="23" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M14 1 4 14h7l-1 9L21 9h-8l2-8z"/></svg>
                </span>{{system}}<i class="radio"></i>
              </button>
            </div>
          </div>
          <div v-if="!config.system">
            <div class="label-row">扩展模块 <small>可多选</small></div>
            <div class="addons">
              <label v-for="(m,i) in modules" :key="m"><input type="checkbox" v-model="config.addons" :value="i"/>{{m}}</label>
              <label><input type="checkbox" :checked="config.platform!==null" @change="config.platform=$event.target.checked?'':null"/>上传平台</label>
            </div>
            <div v-if="config.platform!==null" ref="platformChoices" class="platforms" role="radiogroup" aria-label="上传平台">
              <small>{{config.platform?'接入平台':'请选择平台'}}</small>
              <label v-for="name in platforms" :key="name"><input type="radio" name="platform" v-model="config.platform" :value="name"/>{{name}}</label>
            </div>
          </div>
          <div class="hint" v-else><Icon name="info"/>剩余电流预警系统使用独立配置，无需选择扩展模块。</div>

            <div class="prep"><Icon name="key" :size="16"/>root 密码<span :class="ready?'green':'red'"><Icon :name="ready?'circleCheck':'warning'" :size="15"/>{{prepared||'未确认'}}</span><button class="text-btn" @click="open(connection?'prepare':'connect')">{{connection?'修改':'连接后设置'}}</button></div>
          </fieldset>
          <div class="empty" v-else-if="!installed&&!job">
            <Icon name="box" :size="42"/><h3>{{waiting?'正在检测主机':items['安装目录']||'尚未检测到已安装软件'}}</h3>
            <p>卸载前需核对目录、版本和受管安装回执。</p>
            <button class="control primary" :disabled="locked" @click="connection?scan():open('connect')">{{connection?'重新检测':'连接主机'}}</button>
          </div>
          <fieldset v-else class="fields" :disabled="locked">
            <div><div class="label-row">已安装软件<button class="text-btn catalog-link" @click="open('catalog')">版本适配清单</button></div>
              <div class="package"><Icon name="box" :size="30" class="blue"/><div class="file-info"><strong>{{report?.facts.version||'版本待核实'}}</strong><small>{{items['安装回执']||'待复查'}} · {{rootDir}}</small></div><button class="text-btn" @click="scan">重新检测</button></div>
            </div>
            <div><div class="label-row">服务状态 <small>全部停止后才可执行卸载脚本</small></div>
              <div class="service-list"><div v-for="name in ['StationClient','StationServerService','EMQX','openGauss']" :key="name">{{name}}<small>{{items[serviceNames[name]]||'未知'}}</small></div></div>
            </div>
            <div><div class="label-row">卸载模式</div>
              <label class="mode" v-for="(m,i) in modes" :key="m" :class="{chosen:config.mode===i}"><input type="radio" v-model="config.mode" :value="i"/><span><strong :class="{red:i===2}">{{m}}</strong><small>{{descriptions[i]}}</small></span></label>
            </div>
          </fieldset>
        </section>
        <section class="card flow">
          <div class="card-title"><Icon name="list" class="blue"/><h2>{{removing?'卸载':'安装'}}流程</h2>
            <span class="tag" :class="{failed:blocked,success:complete}">{{job?taskStatus[job.status]:waiting?'检查中':blocked?'已拦截':'待执行'}}</span>
          </div>
          <div class="flow-body">
            <ol><li v-for="([name,sub],i) in steps" :key="name" :class="{done:complete||i<current,active:!complete&&i===current,bad:blocked&&i===current}">
              <div class="marker"><Icon v-if="complete||i<current" name="check" :size="16"/><span v-else>{{i+1}}</span></div>
              <div><strong>{{name}}</strong><small>{{sub}}</small></div>
            </li></ol>
            <template v-if="job">
              <div v-if="executing" class="progress">
                {{job.logs.at(-1)}}
                <template v-if="job.size && current===2"><b>传输 {{transfer}}%</b><progress :value="transfer" max="100"/></template>
                <progress v-else aria-label="任务执行中"/>
              </div>
              <template v-else>
                <div class="outcome" :class="{red:!complete}">{{job.logs.at(-1)}}</div>
                <button class="control primary wide" @click="$router.push({name:complete&&!removing?'software-verify':'software-history'})">{{complete&&!removing?'查看安装验证':'查看操作记录'}}<Icon name="arrow"/></button>
                <button class="text-btn" @click="resetOutcome">返回配置</button>
              </template>
            </template>
            <template v-else>
              <button v-if="reason" class="outcome red" :disabled="locked" @click="resolveReason">{{reason}}<Icon name="arrow" :size="15"/></button>
              <small v-if="blocked" class="red">{{plan.blockers.join('；')}}</small>
              <button class="control wide" :class="removing?'danger':'primary'" :disabled="locked||!canPreview" @click="preview">{{waiting?'检查中…':removing?'预览卸载计划':'预览安装计划'}}<Icon name="arrow"/></button>
            </template>
          </div>
        </section>
      </fieldset>
      <section class="card" v-else>
        <div class="card-title"><Icon :name="icons[page]" class="blue"/><h2>{{page==='software-environment'?'主机环境':page==='software-verify'?'组件验证':'操作记录'}}</h2>
          <span v-if="page==='software-history'" class="tag">{{history.length}} 条记录</span>
          <button v-else class="control primary" :disabled="locked||!connection" @click="scan"><Icon name="refresh" :size="16"/>{{waiting?'检测中…':page==='software-verify'?'开始验证':'重新检测'}}</button>
        </div>
        <template v-if="page==='software-environment'">
          <div class="host-panel"><HostArt/><div><strong>{{target}}</strong><small>{{system}}</small></div><button class="text-btn" :disabled="locked" @click="refresh">刷新连接</button></div>
          <div class="rows"><div v-for="([name,info,state]) in checks" :key="name"><strong>{{name}}</strong>
            <button v-if="name==='版本适配清单'" class="text-btn" @click="open('catalog')">{{info}}<Icon name="chevron" :size="14"/></button>
            <span v-else>{{info}}</span><span :class="tone(state)">{{state}}</span>
          </div></div>
          <details v-if="report" class="raw"><summary>查看全部检测项</summary>
            <div class="rows"><div v-for="(value,key) in items" :key="key"><strong>{{key}}</strong><span>{{value}}</span></div></div>
          </details>
          <div class="actions">
            <button class="control" :disabled="locked||!connection" @click="open('prepare')">现场准备</button>
            <button v-if="installed" class="control" @click="$router.push({name:'software-verify'})">安装验证</button>
            <button class="control primary" :disabled="locked||!connection" @click="$router.push({name:installed?'software-uninstall':'software'})">{{installed?'进入卸载':'进入安装'}}<Icon name="arrow"/></button>
          </div>
        </template>
        <template v-else-if="page==='software-verify'">
          <div class="empty" v-if="!installed"><Icon name="shield" :size="40"/><h3>{{waiting?'正在验证':report?'暂无可验证的安装':'等待检测目标主机'}}</h3></div>
          <template v-else>
            <div class="rows"><div v-for="([name,key]) in verification" :key="key"><strong>{{name}}</strong><span>{{items[key]||'未验证'}}</span><span :class="tone(verificationStatus(key,items[key]))">{{verificationStatus(key,items[key])}}</span></div></div>
            <div class="actions"><small>桌面登录、业务连通性与重启后的自启动需在现场复查。</small><button class="control" :disabled="locked" @click="scan">只读复查</button></div>
          </template>
        </template>
        <div class="rows history" v-else>
          <div v-if="!history.length" class="muted">暂无任务记录</div>
          <button v-for="item in history" :key="item.id" @click="detail=item;open('detail')">
            <strong>{{item.name}}</strong><span>{{new Date(item.started).toLocaleString()}}</span>
            <span :class="item.status==='SUCCEEDED'?'green':item.status==='RUNNING'?'blue':'red'">{{taskStatus[item.status]}}<Icon name="chevron" :size="15"/></span>
          </button>
        </div>
      </section>
      <section class="card logs">
        <div class="card-title"><Icon name="terminal" class="blue"/><h2>执行日志</h2>
          <button class="mini" title="复制日志" @click="copy"><Icon name="copy"/></button><button class="mini" title="展开日志" @click="open('logs')"><Icon name="expand"/></button><button class="mini" :title="folded?'展开':'收起'" @click="folded=!folded"><Icon :name="folded?'down':'up'"/></button>
        </div>
        <div v-show="!folded" class="lines" ref="logBox" role="log"><div v-for="(l,i) in logs" :key="i"><code>{{l.time}}</code><Icon :class="l.tone" :name="l.tone==='ok'?'circleCheck':l.tone==='error'?'warning':'info'" :size="15"/>{{l.message}}</div></div>
      </section>
    </main>
  </div>
  <dialog ref="dialog" :class="{packageDialog:['pack','catalog','plan','remove'].includes(modal)}" @cancel.prevent="!passwordBusy&&open('')" @click.self="!passwordBusy&&open('')">
    <div v-if="modal">
      <div class="card-title"><h2>{{titles[modal]}}</h2><button class="mini" :disabled="passwordBusy" aria-label="关闭" @click="open('')"><Icon name="close"/></button></div>
      <PackagePanel v-if="modal==='pack'" :file="pendingFile" @choose="choose" @close="open('')"/>
      <PasswordPreparation v-else-if="modal==='prepare'&&connection" :connection="connection" :target="target" :prepared="prepared"
        @close="open('')" @busy="passwordBusy=$event" @prepared="setPreparation" @failed="preparationFailed"/>
      <template v-else>
        <div class="dialog-content">
          <template v-if="modal==='connect'">
            <HostArt class="host-art"/>
            <p v-if="error" class="alert" role="alert">{{error}}</p>
            <div class="hint">与 KylinOS 运维策略共用 SSH 连接，连接成功后不会执行部署操作。</div>
            <strong v-if="connection">{{target}}</strong>
            <fieldset v-else :disabled="busy" class="credentials">
              <label>主机 IP 或 DNS<input type="text" v-model.trim="host" maxlength="253"/></label>
              <label>SSH 端口<input type="number" min="1" max="65535" v-model.number="port"/></label>
              <label>SSH 用户名<input type="text" v-model.trim="username" maxlength="64" autocomplete="off"/></label>
              <label>SSH 密码<input type="password" v-model="password" maxlength="2048" autocomplete="new-password"/></label>
            </fieldset>
            <p>{{connection||key?.trusted?'已信任主机指纹':'请通过可信渠道核对指纹'}}<br><code>{{connection?.fingerprint||key?.fingerprint||'尚未获取'}}</code></p>
            <div v-if="!connection" class="actions"><button class="control" :disabled="busy||!host||!Number.isInteger(port)||port<1||port>65535" @click="probe">探测主机指纹</button><button class="control" :disabled="busy||!key||key.trusted" @click="trust">核对并信任指纹</button></div>
          </template>
          <template v-if="modal==='catalog'">
            <p v-if="catalogError" class="alert">{{catalogError}}</p>
            <CatalogPanel v-else-if="catalog" :catalog="catalog" :pkg="pkg" :report="report"/>
            <p v-else>正在读取清单…</p>
          </template>
          <template v-if="modal==='detail'">
            <strong>{{detail.name}} · {{taskStatus[detail.status]}}</strong>
            <p>{{new Date(detail.started).toLocaleString()}}<br/>任务编号 {{detail.id}}</p>
            <p v-if="detail.result">{{detail.result.version}} · {{detail.match}}<br/>SHA-256 {{detail.result.sha256}}</p>
            <div class="lines"><div v-for="(line,i) in detail.logs" :key="i"><code>{{i+1}}</code>{{line}}</div></div>
          </template>
          <p v-if="modal==='stop'" class="alert">确认在下一安全阶段停止 {{execution?.name}}？已生效的变更会保留，请复查主机状态。</p>
          <template v-if="modal==='plan'||modal==='remove'">
            <dl>
              <dt>目标主机</dt><dd>{{target}}</dd><dt>安装目录</dt><dd>{{rootDir}}</dd>
              <template v-if="modal==='plan'">
                <dt>本机文件</dt><dd>{{pkg.name}}</dd><dt>软件版本</dt><dd>{{pkg.version}}</dd>
                <dt>版本适配</dt><dd>{{catalog?'清单 R'+catalog.revision+' · ':''}}{{match.status}}</dd>
                <dt>SHA-256</dt><dd><code>{{pkg.sha256}}</code></dd>
                <dt>系统类型</dt><dd>{{systems[config.system]}}</dd><dt>扩展模块</dt><dd>{{summary}}</dd>
                <dt>现场准备</dt><dd>{{prepared||'未确认'}}</dd>
                <dt>解压后</dt><dd>设置目录可执行权限<br/><code>{{permissionCommand}}</code><br/>递归处理本次新解压的目录，包括普通文件。发现链接、挂载或归属异常会中止。</dd>
                <dt>安装操作</dt><dd>生成配置、初始化数据库、配置消息与站端服务及桌面自启动。防火墙保持原状。</dd>
              </template>
              <template v-else>
                <dt>软件版本</dt><dd>{{plan?.report?.facts.version||'未识别'}}</dd>
                <dt>卸载模式</dt><dd>{{modes[config.mode]}}</dd>
                <dt>服务中断</dt><dd>先退出桌面客户端，再停止站端、EMQX 和数据库。复核停服后按所选模式保护数据。</dd>
                <dt>业务数据</dt><dd :class="{red:config.mode}">{{descriptions[config.mode]}}</dd>
                <dt>移除范围</dt><dd>程序、服务注册及启动项的归属待核实。删除原件须二次核对主机 IP。</dd>
              </template>
            </dl>
            <p v-if="plan?.report">当前检查 · {{plan.report.items['安装目录']}} · 数据盘可用 {{plan.report.items['数据盘可用']}}</p>
            <p v-if="plan?.minimumBytes">包与解压文件至少需 {{sizeText({size:plan.minimumBytes})}}，另需预留数据库、业务数据、临时文件与备份空间。</p>
            <p v-if="plan">{{plan.protection}}{{plan.recheckIp?'。执行前须复核目标 IP。':''}}</p>
            <div v-if="plan" class="hint">{{plan.blockers.join('；')||'预检通过，计划五分钟内有效。'}}</div>
            <template v-if="plan?.executable">
              <p v-if="modal==='plan'&&!ready" class="red">请先在现场准备中确认 root 密码已设置。</p>
              <label>本次 sudo 密码 <input class="control" v-model="sudoPassword" type="password" autocomplete="new-password" placeholder="免密 sudo 可留空"/></label>
              <label v-if="plan.recheckIp">复核目标 IP <input class="control" v-model.trim="targetIp" autocomplete="off"/></label>
              <label v-if="plan.options.mode==='purge'" class="red"><input type="checkbox" v-model="irreversible"/> 我理解业务数据将永久删除，无法恢复</label>
              <label><input type="checkbox" v-model="confirmed"/> 已核对目标与变更范围，执行后不自动重启</label>
            </template>
          </template>
          <div v-if="modal==='logs'" class="lines"><div v-for="(l,i) in logs" :key="i"><code>{{l.time}}</code>{{l.message}}</div></div>
          <template v-if="modal==='help'">
            <p>连接后先到「环境检测 → 现场准备」，或选「软件安装 → root 密码 → 修改」。可记录现场确认，也可单独设置密码。设置成功后仍需独立确认安装计划。</p>
            <p>从电脑选择 ZIP（最大 2 GiB），本机 Java 服务会自动检查内外两层压缩包、识别版本并匹配内容。预检后释放临时文件。确认安装时重新读取所选文件并核对摘要。</p>
            <p>预览会自动检查主机。执行需要匹配的主机授权及脚本摘要。SSH 连接与麒麟运维工具共用。离开目录后清除表单。服务端保留最近 30 次任务记录至服务退出，不断开共享连接。</p>
          </template>
        </div>
        <div class="actions">
          <button class="control" @click="open('')">关闭</button>
          <template v-if="modal==='connect'">
            <button class="control" :disabled="busy" @click="refresh">刷新</button>
            <button v-if="connection" class="control" :disabled="busy" @click="disconnect">断开连接</button>
            <button v-else class="control primary" :disabled="busy||!key?.trusted||!username||!password" @click="connect">连接</button>
          </template>
          <button v-if="modal==='stop'" class="control danger" :disabled="stopping||!executing" @click="open('');stop()">确认停止</button>
          <button v-if="modal==='plan'||modal==='remove'" class="control" :class="modal==='remove'?'danger':'primary'" :disabled="!canExecute" @click="submit">{{modal==='plan'?'确认安装':'确认卸载'}}</button>
        </div>
      </template>
    </div>
  </dialog>
</div>
</template>
<style scoped src="./workbench.css"></style>
<style scoped>
.credentials{display:grid;gap:12px}
.credentials label{display:grid;grid-template-columns:105px 1fr}
.credentials input{min-width:0;padding:8px;border:1px solid var(--line);border-radius:8px}
.rows+.actions,.card>.lines{padding:16px}
.actions{flex-wrap:wrap}
</style>
