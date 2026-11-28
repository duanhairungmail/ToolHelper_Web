/* 固定Node-RED 5.0.10扩展；只调用动作/事件，不模拟点击或改写编辑器核心。 */
;(async function () {
  'use strict'
  const contextResponse = await fetch('/editor/toolhelper-context', { credentials: 'same-origin' })
  if (!contextResponse.ok) return
  const context = await contextResponse.json()
  let loaded = false, connected = false, deployment
  const send = (type, payload = {}) => window.parent.postMessage({
    channel: 'toolhelper-nodered', bridgeVersion: 1, instanceId: context.instanceId, type, ...payload
  }, context.parentOrigin)
  function state() {
    if (!loaded) return
    const workspace = RED.nodes.workspace(RED.workspaces.active())
    send('state', { workspace: workspace?.label || '工作区', dirty: RED.nodes.dirty(), connected })
  }
  function finish(status, message) {
    if (!deployment) return
    clearTimeout(deployment.timer)
    send('result', { requestId: deployment.requestId, status, message })
    deployment = undefined
    state()
  }
  // 主题脚本可能晚于flows:loaded完成；以本版本公开模型及comms状态共同判定。
  const wait = setInterval(() => {
    if (!window.RED?.events || !RED.comms?.on || !RED.actions) return
    clearInterval(wait)
    RED.events.on('flows:loaded', () => { loaded = true; state() })
    RED.events.on('workspace:change', state)
    RED.events.on('workspace:dirty', state)
    RED.events.on('flows:change', state)
    RED.events.on('deploy', () => finish('SUCCEEDED', '流程已部署；设备状态请查看节点与Debug'))
    RED.comms.on('connect', () => {
      loaded = true; connected = true
      document.documentElement.classList.add('toolhelper-integrated')
      send('ready'); state()
    })
    RED.comms.on('disconnect', () => { connected = false; state() })
    // 原生部署的失败没有RED事件；只观察实际POST结果，不接管请求或绕过revision校验。
    window.jQuery(document).ajaxError((_event, xhr, settings) => {
      if ((settings.type || '').toUpperCase() === 'POST' && /(^|\/)flows$/.test(settings.url)) {
        finish(xhr.status === 0 ? 'UNKNOWN' : 'FAILED', xhr.status === 409
          ? '流程版本冲突，请在编辑器处理冲突后重新部署' : `部署未完成（HTTP ${xhr.status}），请查看编辑器提示`)
      }
    })
  }, 25)
  setTimeout(() => clearInterval(wait), 30_000)
  window.addEventListener('message', event => {
    const message = event.data
    if (event.source !== window.parent || event.origin !== context.parentOrigin || !message
        || message.channel !== 'toolhelper-nodered' || message.instanceId !== context.instanceId
        || message.bridgeVersion !== 1 || typeof message.requestId !== 'string'
        || !/^[a-f0-9-]{36}$/.test(message.requestId)) return
    const result = (status, text) => send('result', { requestId: message.requestId, status, message: text })
    if (!loaded || !connected || Date.now() >= context.expiresAt) return result('FAILED', '编辑器未连接或会话已过期')
    const actions = { import: 'core:show-import-dialog', export: 'core:show-export-dialog', debug: 'core:show-debug-tab' }
    try {
      if (message.action === 'ping') { state(); return result('SUCCEEDED', '编辑器已连接') }
      if (message.action === 'deploy') {
        if (deployment) return result('FAILED', '已有部署等待结果，请先在编辑器完成当前操作')
        if (!RED.nodes.dirty()) return result('SUCCEEDED', '当前没有未部署修改')
        const types = { full: 'full', flows: 'modified-flows', nodes: 'modified-nodes' }
        if (!types[message.deployType]) return result('FAILED', '不支持的部署类型')
        RED.actions.invoke('core:set-deploy-type-to-' + types[message.deployType])
        deployment = { requestId: message.requestId, timer: setTimeout(() => finish('UNKNOWN', '尚未取得部署结果，请核对编辑器；未自动重试'), 60_000) }
        RED.actions.invoke('core:deploy-flows')
      } else if (actions[message.action]) {
        RED.actions.invoke(actions[message.action])
        result('SUCCEEDED', message.action === 'debug' ? '已定位Debug' : '已打开编辑器对话框')
      }
    } catch (_error) { finish('FAILED', '编辑器动作执行失败'); result('FAILED', '编辑器动作执行失败') }
  })
  setInterval(() => {
    if (Date.now() >= context.expiresAt) { connected = false; send('expired'); return }
    state()
  }, 5000)
})().catch(() => {
  // 宿主或认证不可达时不宣称就绪；Vue握手超时提示重新连接，不记录票据或业务数据。
  console.error('TOOLHELPER_BRIDGE_INITIALIZATION_FAILED')
})
