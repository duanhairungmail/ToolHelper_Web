import { request, RequestError } from '../utils/request.js'

export function createSoftwareApi(transport = request) {
  let session
  async function call(path, method = 'GET', body, retry = true, signal, confirmation, sudo) {
    session ??= transport('/api/v1/session', { headers: { 'X-ToolHelper-Client': 'web' } })
      .then(({ data }) => {
        if (!data?.token) throw new RequestError('本机会话无效')
        return data.token
      }).catch(error => { session = null; throw error })
    const token = await session
    try {
      const upload = method === 'PUT'
      const headers = { 'X-ToolHelper-Session': token }
      if (sudo) headers['X-ToolHelper-Sudo'] = encodeURIComponent(sudo)
      if (upload) {
        headers['Content-Type'] = 'application/octet-stream'
        if (confirmation) {
          headers['X-ToolHelper-Plan'] = confirmation.planId
          headers['X-ToolHelper-Confirmed'] = String(confirmation.confirmed)
          headers['X-ToolHelper-Prepared'] = String(confirmation.rootPrepared)
        } else headers['X-ToolHelper-Filename'] = encodeURIComponent(body.name)
      } else if (body) headers['Content-Type'] = 'application/json'
      const { data } = await transport('/api/v1/software' + path, {
        method, headers, signal, timeout: upload ? 600000 : path === '/root-password' ? 55000 : 40000,
        body: upload ? body : body && JSON.stringify(body)
      })
      return data
    } catch (error) {
      if (error.status === 401) {
        session = null
        if (method === 'GET' && retry) return call(path, method, body, false)
      }
      throw error
    }
  }
  return {
    capabilities: () => call('/capabilities'),
    catalog: () => call('/catalogs/current'),
    preparePassword: connectionId => call('/root-password/prepare', 'POST', { connectionId }),
    changePassword: change => call('/root-password', 'POST', change, false),
    upload: (file, signal) => call('/packages/upload', 'PUT', file, false, signal),
    active: () => call('/tasks/active'),
    task: id => call('/tasks/' + encodeURIComponent(id)),
    cancel: id => call('/tasks/' + encodeURIComponent(id), 'DELETE'),
    history: () => call('/history'),
    scan: (connectionId, verify) => call(verify ? '/verifications' : '/scans', 'POST', { connectionId }),
    execute: (confirmation, file, sudo) => file
      ? call('/executions', 'PUT', file, false, undefined, confirmation, sudo)
      : call('/executions', 'POST', confirmation, false, undefined, undefined, sudo),
    preview: options => call('/plans', 'POST', options)
  }
}
export const softwareApi = createSoftwareApi()
