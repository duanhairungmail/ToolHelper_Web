import {ref,computed,onMounted,onUnmounted,watch} from 'vue'
import {kylinOpsApi as api} from '../../api/kylinOps.js'

// 只共享已有的 SSH 连接，不加载或取消其他运维任务。
export function useConnection(record){
  const connection=ref(null),host=ref(''),port=ref(22),username=ref(''),password=ref('')
  const key=ref(null),busy=ref(false),error=ref('')
  const controller=new AbortController()
  const signal=controller.signal
  const target=computed(()=>connection.value
    ? connection.value.username+'@'+connection.value.host+':'+connection.value.port : '未连接')
  watch([host,port],()=>{key.value=null;password.value=''})
  async function run(action){
    if(busy.value)return
    busy.value=true
    error.value=''
    try{await action()}
    catch(failure){
      if(!signal.aborted){error.value=failure.message;record(error.value,'error')}
    }finally{busy.value=false}
  }
  const refresh=(silent=false)=>run(async()=>{
    const previous=connection.value?.connectionId
    try{
      const current=await api.current(signal)
      connection.value=current?.connected?current:null
    }catch(failure){
      connection.value=null
      throw failure
    }
    if(silent!==true||previous!==connection.value?.connectionId)
      record('SSH · '+target.value,connection.value?'ok':'info')
  })
  const probe=()=>run(async()=>{
    key.value=null
    key.value=await api.probe({host:host.value.trim(),port:Number(port.value)},signal)
  })
  function trust(){
    const k=key.value
    if(!k||!confirm('请通过可信渠道核实 '+k.host+':'+k.port+' 的指纹，确认信任？\n'+k.fingerprint))return
    return run(async()=>{key.value=await api.trust({host:k.host,port:k.port,fingerprint:k.fingerprint,confirmed:true},signal)})
  }
  function connect(){
    if(!key.value?.trusted||!username.value.trim()||!password.value)return
    return run(async()=>{
      const request=api.connect({host:host.value.trim(),port:Number(port.value),username:username.value.trim(),password:password.value},signal)
      password.value=''
      connection.value=await request
      record('SSH 已连接 · '+target.value)
    })
  }
  function disconnect(){
    if(!connection.value||!confirm('此连接与 KylinOS 运维策略共用，确定断开？'))return
    return run(async()=>{
      await api.disconnect(connection.value.connectionId,signal)
      connection.value=null
      key.value=null
      record('SSH 已断开','info')
    })
  }
  let timer
  onMounted(()=>{
    refresh()
    timer=setInterval(()=>{if(connection.value)refresh(true)},15000)
  })
  onUnmounted(()=>{clearInterval(timer);controller.abort();password.value=''})
  return {connection,host,port,username,password,key,busy,error,target,refresh,probe,trust,connect,disconnect}
}
