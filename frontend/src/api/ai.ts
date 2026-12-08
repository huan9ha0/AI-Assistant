import router from '@/router'
import { useUserStore } from '@/stores/user'
import request from '@/api/request'

export interface AiDiagnosticsStatus {
  configured: boolean
  enabled: boolean
  expiresAt?: string
  platformUrl?: string
}

export interface AiChatRequest {
  message: string
  conversationId?: string
}

export interface AiStreamError {
  code?: number | string
  message: string
}

export interface AiStreamHandlers {
  onDiagnostic?: (url: string) => void
  onSession?: (conversationId: string) => void
  onProgress?: (message: string) => void
  onAnswerDelta?: (text: string) => void
  onError?: (error: AiStreamError) => void
}

interface ResultError {
  code?: number
  message?: string
}

interface SseEvent {
  event: string
  data: string
}

function parseSseEvents(buffer: string): { events: SseEvent[]; remaining: string } {
  const events: SseEvent[] = []
  const separator = /\r\n\r\n|\n\n|\r\r/g
  let blockStart = 0
  let match: RegExpExecArray | null

  while ((match = separator.exec(buffer)) !== null) {
    const block = buffer.slice(blockStart, match.index)
    blockStart = match.index + match[0].length
    let event = 'message'
    const data: string[] = []

    for (const line of block.split(/\r\n|\n|\r/)) {
      if (!line || line.startsWith(':')) continue
      const separator = line.indexOf(':')
      const field = separator === -1 ? line : line.slice(0, separator)
      const value = separator === -1 ? '' : line.slice(separator + 1).replace(/^ /, '')
      if (field === 'event') event = value
      if (field === 'data') data.push(value)
    }

    if (data.length) events.push({ event, data: data.join('\n') })
  }

  return { events, remaining: buffer.slice(blockStart) }
}

function parseEventData<T>(event: SseEvent): T {
  try {
    return JSON.parse(event.data) as T
  } catch {
    throw new Error('AI 客服返回了无法解析的消息，请稍后重试')
  }
}

async function readError(response: Response): Promise<ResultError> {
  try {
    return await response.json() as ResultError
  } catch {
    return response.ok ? {} : { message: `请求失败：${response.status}` }
  }
}

function handleUnauthorized(message?: string) {
  useUserStore().logout()
  router.replace('/login')
  throw new Error(message || '登录已失效，请重新登录')
}

function dispatchEvent(event: SseEvent, handlers: AiStreamHandlers, demo: boolean) {
  switch (event.event) {
    case 'diagnostic':
      handlers.onDiagnostic?.(parseEventData<{ url: string }>(event).url)
      return
    case 'session':
      handlers.onSession?.(parseEventData<{ conversationId: string }>(event).conversationId)
      return
    case 'progress':
      handlers.onProgress?.(parseEventData<{ message: string }>(event).message)
      return
    case 'answer_delta':
      handlers.onAnswerDelta?.(parseEventData<{ text: string }>(event).text)
      return
    case 'error': {
      const error = parseEventData<AiStreamError>(event)
      if (!demo && Number(error.code) === 401) handleUnauthorized(error.message)
      handlers.onError?.(error)
      return true
    }
    case 'done':
      return true
  }
}

function demoChatPath(username: string) {
  return `/api/demo/${encodeURIComponent(username)}/chat`
}

export const aiApi = {
  diagnostics() {
    return request.get<unknown, AiDiagnosticsStatus>('/api/ai/diagnostics')
  },
  /** 清空指定会话在后端的记忆（消息与摘要），不影响其他会话。 */
  async clearMemory(conversationId: string, demoUsername?: string) {
    if (demoUsername) {
      const params = new URLSearchParams({ conversationId })
      const response = await fetch(`${demoChatPath(demoUsername)}/memory?${params}`, { method: 'DELETE' })
      if (!response.ok) throw new Error('无法清除演示会话')
      return
    }
    return request.delete<void, void>('/api/ai/chat/memory', { params: { conversationId } })
  },
  configureDiagnostics(enabled: boolean) {
    return request.post<unknown, AiDiagnosticsStatus>('/api/ai/diagnostics', { enabled })
  },
  async chat(data: AiChatRequest, handlers: AiStreamHandlers, signal?: AbortSignal, demoUsername?: string) {
    const token = demoUsername ? '' : useUserStore().token
    const path = demoUsername ? demoChatPath(demoUsername) : '/api/ai/chat'
    const response = await fetch(path, {
      method: 'POST',
      headers: {
        Accept: 'text/event-stream, application/json',
        'Content-Type': 'application/json',
        ...(token ? { Authorization: `Bearer ${token}` } : {})
      },
      body: JSON.stringify({ ...data, action: 'MESSAGE' }),
      signal
    }).catch((error: unknown) => {
      if (signal?.aborted) throw error
      throw new Error('无法连接 AI 客服，请稍后重试')
    })

    const contentType = response.headers.get('content-type') || ''
    if (!response.ok || !contentType.toLowerCase().startsWith('text/event-stream')) {
      const error = await readError(response)
      if (!demoUsername && (response.status === 401 || error.code === 401)) {
        handleUnauthorized(error.message)
      }
      throw new Error(error.message || 'AI 客服未返回对话消息，请稍后重试')
    }

    if (!response.body) {
      throw new Error('AI 服务未建立响应流')
    }

    const reader = response.body.getReader()
    const decoder = new TextDecoder()
    let buffer = ''

    try {
      while (true) {
        const { value, done } = await reader.read().catch((error: unknown) => {
          if (signal?.aborted) throw error
          throw new Error('回答连接已中断，请重新提问')
        })
        buffer += decoder.decode(value, { stream: !done })
        const parsed = parseSseEvents(buffer)
        buffer = parsed.remaining
        if (parsed.events.some((event) => dispatchEvent(event, handlers, Boolean(demoUsername)))) return
        if (done) break
      }
    } finally {
      void reader.cancel().catch(() => {})
      reader.releaseLock()
    }

    throw new Error('回答连接已中断，请重新提问')
  }
}
