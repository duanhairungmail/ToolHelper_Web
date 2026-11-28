import { request, RequestError } from '../utils/request.js'

export function createNodeRedApi(transport = request) {
  let token, bootstrap
  async function session(signal) {
    if (!bootstrap) bootstrap = transport('/api/v1/session', { headers: { 'X-ToolHelper-Client': 'web' }, signal })
      .then(result => {
        if (!result.data?.token) throw new RequestError('本机会话无效', { code: 'INVALID_RESPONSE' })
        token = result.data.token
      }).finally(() => { bootstrap = undefined })
    await bootstrap
  }
  async function call(path, body, signal, retried = false) {
    if (!token) await session(signal)
    try {
      const result = await transport('/api/v1/nodered' + path, {
        method: body === undefined ? 'GET' : 'POST', signal,
        headers: { 'X-ToolHelper-Session': token, ...(body === undefined ? {} : {
          'Content-Type': 'application/json', 'Idempotency-Key': globalThis.crypto.randomUUID()
        }) }, ...(body === undefined ? {} : { body: JSON.stringify(body) })
      })
      return result.data
    } catch (failure) {
      if (failure.status === 401) {
        token = undefined
        if (body === undefined && !retried) { await session(signal); return call(path, body, signal, true) }
      }
      throw failure
    }
  }
  return {
    status: signal => call('/status', undefined, signal),
    logs: signal => call('/logs', undefined, signal),
    updateCheck: signal => call('/update-check', undefined, signal),
    task: (id, signal) => call('/tasks/' + encodeURIComponent(id), undefined, signal),
    editorSession: (parentOrigin, signal) => call('/editor-session', { parentOrigin }, signal),
    command: (action, body, signal) => call('/' + action, body, signal),
    httpCredentials: signal => call('/http-credentials', { confirmed: true }, signal)
  }
}
export const nodeRedApi = createNodeRedApi()
