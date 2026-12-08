import { request, RequestError } from '../utils/request.js'

const root = '/api/v1/app-update'

export function createAppUpdateApi(transport = request) {
  let token
  let sessionPromise
  async function getToken(signal) {
    if (!sessionPromise) sessionPromise = transport('/api/v1/session', {
      headers: { 'X-ToolHelper-Client': 'web' }, signal
    }).then(result => {
      if (!result.data?.token) throw new RequestError('本机会话响应无效', { code: 'INVALID_RESPONSE' })
      token = result.data.token
      return token
    }).finally(() => { sessionPromise = undefined })
    return sessionPromise
  }
  async function call(path, { body, signal, key } = {}, retried = false) {
    if (!token) await getToken(signal)
    const options = { body, signal, key }
    return transport(root + path, {
      method: body === undefined ? 'GET' : 'POST', signal,
      headers: {
        'X-ToolHelper-Session': token,
        ...(body === undefined ? {} : { 'Content-Type': 'application/json', 'Idempotency-Key': key || crypto.randomUUID() })
      },
      ...(body === undefined ? {} : { body: JSON.stringify(body) })
    }).then(result => result.data).catch(error => {
      if (error.status === 401) {
        token = undefined
        if (body === undefined && !retried) return call(path, options, true)
      }
      throw error
    })
  }
  return {
    status: signal => call('/status', { signal }),
    check: signal => call('/check', { signal }),
    download: (selectionId, signal) => call('/download', { signal, body: { selectionId, confirmed: true } }),
    task: (taskId, signal) => call(`/tasks/${encodeURIComponent(taskId)}`, { signal }),
    apply: (taskId, signal) => call('/apply', { signal, body: { taskId, confirmed: true } })
  }
}

export const appUpdateApi = createAppUpdateApi()
