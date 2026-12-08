import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import { aiApi } from '@/api/ai'

interface UserMessage {
  role: 'user'
  content: string
}

interface AssistantMessage {
  role: 'assistant'
  content: string
  progress: string[]
  status: 'streaming' | 'done' | 'interrupted' | 'error'
  error?: string
  diagnosticUrl?: string
}

interface Conversation {
  key: number
  conversationId?: string
  title: string
  messages: (UserMessage | AssistantMessage)[]
}

interface ChatHistory {
  selectedKey?: number
  conversations: Conversation[]
}

const HISTORY_LIMIT = 30

function readHistory(storageKey: string): ChatHistory {
  try {
    const raw = sessionStorage.getItem(storageKey)
    if (raw) {
      const history = JSON.parse(raw) as ChatHistory
      for (const conversation of history.conversations) {
        for (const message of conversation.messages) {
          if (message.role === 'assistant' && message.status === 'streaming') {
            message.status = 'interrupted'
          }
        }
      }
      return history
    }
  } catch { /* 存储不可用时仍可在页面内对话。 */ }
  return { conversations: [] }
}

function safeDiagnosticUrl(value: string) {
  try {
    const url = new URL(value)
    if (['http:', 'https:'].includes(url.protocol) && !url.username && !url.password) return url.href
  } catch { /* 忽略无效链接。 */ }
}

export function useAiChat(storageKey: string, demoUsername?: string) {
  const history = ref(readHistory(storageKey))
  const conversations = computed(() => history.value.conversations)
  const current = computed(() => conversations.value.find(({ key }) => key === history.value.selectedKey))
  const request = shallowRef<{ key: number; controller: AbortController }>()
  const nextKey = () => 1 + Math.max(0, ...conversations.value.map(({ key }) => key))

  function saveHistory() {
    try {
      // 诊断链接仅供当前页面查看。
      const snapshot = JSON.stringify(history.value, (key, value) => key === 'diagnosticUrl' ? undefined : value)
      sessionStorage.setItem(storageKey, snapshot)
    } catch { /* 保留页面中的对话，后续请求可以继续。 */ }
  }

  function selectConversation(key?: number) {
    history.value.selectedKey = key
    saveHistory()
  }

  async function send(message: string) {
    if (request.value || !message) return

    const key = current.value?.key ?? nextKey()
    const existing = conversations.value.findIndex((conversation) => conversation.key === key)
    const conversation = existing === -1
      ? { key, title: message, messages: [] }
      : conversations.value.splice(existing, 1)[0]
    conversations.value.unshift(conversation)
    conversations.value.splice(HISTORY_LIMIT)
    const thread = conversations.value[0]
    thread.messages.push({ role: 'user', content: message })
    const index = thread.messages.push({ role: 'assistant', content: '', progress: [], status: 'streaming' }) - 1
    const answer = thread.messages[index] as AssistantMessage
    const controller = new AbortController()
    request.value = { key, controller }
    selectConversation(key)

    try {
      await aiApi.chat({ message, conversationId: thread.conversationId }, {
        onSession: (conversationId) => {
          thread.conversationId = conversationId
          saveHistory()
        },
        onProgress: (progress) => {
          if (progress && answer.progress[answer.progress.length - 1] !== progress) answer.progress.push(progress)
        },
        onAnswerDelta: (delta) => { answer.content += delta },
        onDiagnostic: (url) => { answer.diagnosticUrl = safeDiagnosticUrl(url) },
        onError: (error) => {
          answer.status = 'error'
          answer.error = error.message || '处理失败，请稍后重试'
        }
      }, controller.signal, demoUsername)
      if (answer.status === 'streaming') answer.status = 'done'
    } catch (error) {
      if (controller.signal.aborted) {
        answer.status = 'interrupted'
      } else {
        answer.status = 'error'
        answer.error = error instanceof Error ? error.message : '请求失败，请稍后重试'
      }
    } finally {
      request.value = undefined
      saveHistory()
    }
  }

  function stop() {
    request.value?.controller.abort()
  }

  /** 删除一个会话：后端记忆失败不阻塞本地删除，否则用户会一直删不掉。 */
  async function removeConversation(key: number) {
    const target = conversations.value.find((conversation) => conversation.key === key)
    if (!target) return

    if (request.value?.key === key) stop()
    if (target.conversationId) {
      try {
        await aiApi.clearMemory(target.conversationId, demoUsername)
      } catch { /* 记忆到期会自行清理，删除本地条目优先。 */ }
    }

    history.value.conversations = conversations.value.filter((conversation) => conversation.key !== key)
    if (history.value.selectedKey === key) {
      history.value.selectedKey = history.value.conversations[0]?.key
    }
    saveHistory()
  }

  onBeforeUnmount(() => {
    stop()
    saveHistory()
  })

  return { conversations, current, request, selectConversation, removeConversation, send, stop }
}
