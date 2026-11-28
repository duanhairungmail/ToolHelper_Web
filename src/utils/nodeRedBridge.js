/** 跨Origin桥只接受当前iframe、当前实例及有限消息；过期实例不能更新页面。 */
export function validNodeRedMessage(event, session, frameWindow) {
  const value = event.data
  if (!session || !frameWindow || event.source !== frameWindow || event.origin !== session.editorOrigin
      || !value || value.channel !== 'toolhelper-nodered' || value.bridgeVersion !== 1
      || value.instanceId !== session.instanceId || !['ready', 'state', 'result', 'expired'].includes(value.type)) return false
  if (value.type === 'state') return typeof value.workspace === 'string' && value.workspace.length <= 1024
    && typeof value.dirty === 'boolean' && typeof value.connected === 'boolean'
  if (value.type === 'result') return typeof value.requestId === 'string' && /^[a-f0-9-]{36}$/.test(value.requestId)
    && ['SUCCEEDED', 'FAILED', 'UNKNOWN'].includes(value.status) && typeof value.message === 'string' && value.message.length <= 2048
  return true
}
