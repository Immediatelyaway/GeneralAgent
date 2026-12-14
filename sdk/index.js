/** Use one client per signed-in session. The host owns login, cookies and authorization. */
export class AgentError extends Error {
  constructor(status, error) {
    super(error?.message || 'GeneralAgent request failed (' + status + ')')
    this.name = 'AgentError'
    this.status = status
    this.code = error?.code
    this.requestId = error?.requestId
  }
}

function id(value) {
  if (typeof value !== 'string' || !/^[1-9]\d*$/.test(value)) throw new TypeError('Expected a numeric ID string')
  return value
}

function delay(ms, signal) {
  return new Promise((resolve, reject) => {
    signal.throwIfAborted()
    const abort = () => { clearTimeout(timer); reject(signal.reason) }
    const timer = setTimeout(() => { signal.removeEventListener('abort', abort); resolve() }, ms)
    signal.addEventListener('abort', abort, {once:true})
  })
}

export function createAgentClient({baseUrl = '/api/v1', fetch: send = globalThis.fetch} = {}) {
  const root = baseUrl.replace(/\/+$/, '')
  const path = chatId => '/agent/chats/' + id(chatId)

  async function request(endpoint, {method = 'GET', body, signal} = {}) {
    const headers = {Accept: 'application/json'}
    if (method !== 'GET') {
      const csrf = await request('/auth/csrf', {signal})
      headers[csrf.headerName] = csrf.token
      headers['Content-Type'] = 'application/json'
    }
    const response = await send(root + endpoint, {
      method, headers, credentials:'same-origin', signal,
      body: body === undefined ? undefined : JSON.stringify(body)
    })
    if (response.status === 204) return
    const envelope = await response.json().catch(() => null)
    if (!response.ok || !envelope || !('data' in Object(envelope))) throw new AgentError(response.status, envelope)
    return envelope.data
  }

  const chat = (chatId, signal) => request(path(chatId), {signal})
  return {
    session: () => request('/agent/session'),
    tools: () => request('/agent/tools'),
    models: async () => (await request('/agent/models')).items,
    listChats: (q = '') => request('/agent/chats?q=' + encodeURIComponent(q)),
    createChat: (settings = {}) => request('/agent/chats', {method:'POST', body:settings}),
    chat,
    send: (chatId, text, attachments = []) => request(path(chatId) + '/turns', {
      method:'POST', body:{text, attachments}
    }),
    codex(chatId, goal, attachments = []) {
      if (typeof goal !== 'string' || !goal.trim() || goal.trim().length>19993)
        throw new TypeError('Expected a non-empty Codex goal of up to 19993 characters')
      if (!Array.isArray(attachments) || attachments.length>1 || attachments.some(a=>!['TEXT','FILE'].includes(a?.kind)))
        throw new TypeError('Codex accepts at most one text or DOCX attachment')
      return request(path(chatId) + '/turns', {
        method:'POST', body:{text:'/codex ' + goal.trim(),attachments}
      })
    },
    flow(chatId, steps, attachments = []) {
      if (!Array.isArray(steps) || steps.length < 2 || steps.length > 6)
        throw new TypeError('Expected 2 to 6 steps')
      const commands = Array.from(steps, step => {
        if (typeof step?.name !== 'string' || !/^[a-z][a-z0-9_]{0,39}$/.test(step.name))
          throw new TypeError('Invalid tool name')
        const argument = step.argument ?? ''
        if (typeof argument !== 'string' || argument.includes('|>'))
          throw new TypeError('Pass data containing |> as a text attachment')
        return ('/' + step.name + ' ' + argument).trimEnd()
      })
      return request(path(chatId) + '/turns', {
        method:'POST', body:{text:'/flow ' + commands.join(' |> '), attachments}
      })
    },
    resolve: (chatId, pendingId, decision) => request(path(chatId) + '/resolve', {
      method:'POST', body:{pendingId, decision}
    }),
    cancel: taskId => request('/tasks/' + id(taskId) + '/cancel', {method:'POST'}),
    eventsUrl: taskId => root + '/tasks/' + id(taskId) + '/events',
    async wait(chatId, {signal, timeoutMs = 120000, intervalMs = 600} = {}) {
      if (!Number.isFinite(intervalMs) || intervalMs < 50) throw new RangeError('intervalMs must be at least 50')
      const timeout = AbortSignal.timeout(timeoutMs)
      const stop = signal ? AbortSignal.any([signal, timeout]) : timeout
      while (true) {
        stop.throwIfAborted()
        const state = await chat(chatId, stop)
        if (state.pending || !state.chat.busy) return state
        await delay(intervalMs, stop)
      }
    }
  }
}
