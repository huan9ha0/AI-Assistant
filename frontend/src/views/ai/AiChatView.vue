<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { aiApi, type AiDiagnosticsStatus } from '@/api/ai'
import AssistantMarkdownContent from '@/components/ai/AssistantMarkdownContent.vue'
import ZhixingIcon from '@/components/ai/ZhixingIcon.vue'
import { useUserStore } from '@/stores/user'
import { useAiChat } from './useAiChat'

const props = defineProps<{ demoAccount?: { username: string; question: string } }>()
const demo = props.demoAccount
const defaultSuggestions = [
  { icon: 'sales', label: '销售情况', question: '最近一个月销售情况' },
  { icon: 'inventory', label: '库存不足', question: '哪些商品库存不足' },
  { icon: 'purchase', label: '采购成本', question: '采购成本有什么变化' },
  { icon: 'policy', label: '审批制度', question: '采购审批制度有哪些要求？' }
] as const
const suggestions = demo
  ? [{ icon: 'sales', label: '试问一条', question: demo.question }] as const
  : defaultSuggestions

const router = useRouter()
const userStore = useUserStore()
const account = demo ? null : userStore.user
const isAdmin = computed(() => !demo && userStore.roleId === 1)
const storageKey = demo ? `inventory.zhixing:demo:${demo.username}` : `inventory.zhixing:${account?.id}:${account?.merchantId ?? ''}:${account?.roleId}`
const { conversations, current, request, selectConversation, removeConversation, send, stop } = useAiChat(storageKey, demo?.username)
const input = ref('')
const textarea = ref<HTMLTextAreaElement>()
const messageArea = ref<HTMLElement>()
const menuButton = ref<HTMLButtonElement>()
const sidebarOpen = ref(false)
const diagnostics = ref<AiDiagnosticsStatus>()
const diagnosticBusy = ref(false)
const readingLatest = ref(true)

const messages = computed(() => current.value?.messages ?? [])
const latest = computed(() => messages.value[messages.value.length - 1])
const currentStreaming = computed(() => !!request.value && request.value.key === current.value?.key)

function trackScroll() {
  const area = messageArea.value
  if (area) readingLatest.value = area.scrollHeight - area.clientHeight - area.scrollTop < 72
}

function scrollToLatest() {
  const area = messageArea.value
  if (area) area.scrollTop = area.scrollHeight
}

watch(() => current.value?.key, () => {
  readingLatest.value = true
  scrollToLatest()
}, { flush: 'post' })
watch(() => {
  const last = latest.value
  return last?.role === 'assistant' ? [last.content, last.progress.length, last.status, last.diagnosticUrl] : last
}, () => {
  if (readingLatest.value) scrollToLatest()
}, { flush: 'post' })

function submit() {
  const question = input.value.trim()
  if (!question || request.value) return
  input.value = ''
  readingLatest.value = true
  void send(question)
}

function onComposerKeydown(event: KeyboardEvent) {
  if (event.key !== 'Enter' || event.shiftKey || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  submit()
}

function chooseQuestion(question: string) {
  input.value = question
  sidebarOpen.value = false
  void nextTick(() => textarea.value?.focus())
}

function openConversation(key?: number) {
  selectConversation(key)
  input.value = ''
  sidebarOpen.value = false
  void nextTick(() => textarea.value?.focus())
}

function closeSidebar() {
  if (!sidebarOpen.value) return
  sidebarOpen.value = false
  void nextTick(() => menuButton.value?.focus())
}

async function refreshDiagnostics(visible: boolean) {
  if (!visible || !isAdmin.value) return
  try {
    diagnostics.value = await aiApi.diagnostics()
  } catch { /* 公共请求层已提示。 */ }
}

async function toggleDiagnostics() {
  if (!diagnostics.value?.configured || diagnosticBusy.value) return
  diagnosticBusy.value = true
  try {
    diagnostics.value = await aiApi.configureDiagnostics(!diagnostics.value.enabled)
    ElMessage.success(diagnostics.value.enabled ? '已开启诊断采集，十分钟后自动关闭' : '诊断采集已关闭')
  } catch { /* 公共请求层已提示。 */ }
  finally { diagnosticBusy.value = false }
}

/** 删除会话前确认一次，避免误点丢失上下文。 */
async function confirmRemove(key: number) {
  const target = conversations.value.find((conversation) => conversation.key === key)
  if (!target) return
  try {
    await ElMessageBox.confirm(`删除后该对话的记录会一并清除，确定删除「${target.title}」吗？`, '删除对话', {
      type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消'
    })
  } catch {
    return
  }
  await removeConversation(key)
}

function logout() {
  stop()
  userStore.logout()
  void router.replace('/login')
}
</script>

<template>
  <div class="zhixing" @keydown.esc="closeSidebar">
    <button v-if="sidebarOpen" class="sidebar-backdrop" type="button" aria-label="关闭对话侧栏" @click="closeSidebar" />

    <aside id="zhixing-sidebar" class="chat-sidebar" :class="{ 'sidebar-open': sidebarOpen }" aria-label="对话侧栏">
      <div class="chat-brand">
        <ZhixingIcon name="brand" />
        <h1>AI 客服</h1>
      </div>

      <button class="new-chat" type="button" @click="openConversation()">
        <ZhixingIcon name="plus" />
        <span>新对话</span>
      </button>

      <section class="chat-history" aria-labelledby="chat-history-label">
        <h2 id="chat-history-label">{{ conversations.length ? '历史对话' : '提问示例' }}</h2>
        <ul v-if="conversations.length">
          <li v-for="conversation in conversations" :key="conversation.key" class="history-row">
            <button type="button" class="history-item" :title="conversation.title"
              :aria-current="current?.key === conversation.key ? 'true' : undefined"
              @click="openConversation(conversation.key)">
              {{ conversation.title }}
            </button>
            <button type="button" class="history-delete" :aria-label="`删除对话：${conversation.title}`"
              :title="`删除对话：${conversation.title}`" @click.stop="confirmRemove(conversation.key)">
              <ZhixingIcon name="trash" />
            </button>
          </li>
        </ul>
        <ul v-else>
          <li v-for="suggestion in suggestions.slice(0, 3)" :key="suggestion.label">
            <button type="button" class="history-item" @click="chooseQuestion(suggestion.question)">
              {{ suggestion.question }}
            </button>
          </li>
        </ul>
      </section>

      <el-dropdown v-if="!demo" class="account-menu" placement="top-start" trigger="click" @visible-change="refreshDiagnostics">
        <button type="button" class="account-button" aria-label="账号菜单">
          <span class="account-avatar"><ZhixingIcon name="user" /></span>
          <span class="account-name">{{ isAdmin ? '管理员' : account?.roleName || '当前账号' }}</span>
          <ZhixingIcon name="chevron" class="account-chevron" />
        </button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item @click="router.push('/')">业务工作台</el-dropdown-item>
            <el-dropdown-item @click="router.push('/profile/info')">个人信息</el-dropdown-item>
            <el-dropdown-item v-if="isAdmin && diagnostics?.configured" :disabled="diagnosticBusy" @click="toggleDiagnostics">
              {{ diagnostics.enabled ? '关闭诊断采集' : '开启诊断采集' }}
            </el-dropdown-item>
            <el-dropdown-item divided @click="logout">退出登录</el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </aside>

    <main class="chat-main" aria-label="AI 客服对话">
      <button ref="menuButton" type="button" class="mobile-menu-button" aria-label="打开对话侧栏"
        :aria-expanded="sidebarOpen" aria-controls="zhixing-sidebar" @click="sidebarOpen = true">
        <ZhixingIcon name="menu" />
      </button>

      <div v-if="!messages.length" class="quick-prompts" aria-label="快捷提问">
        <button v-for="suggestion in suggestions" :key="suggestion.label" type="button" class="quick-prompt"
          @click="chooseQuestion(suggestion.question)">
          <ZhixingIcon :name="suggestion.icon" />
          <span>{{ suggestion.label }}</span>
        </button>
      </div>

      <div v-else ref="messageArea" class="chat-feed" @scroll.passive="trackScroll">
        <div class="chat-transcript">
          <article v-for="(message, index) in messages" :key="`${current?.key}-${index}`" class="chat-message" :class="`chat-message--${message.role}`">
            <p v-if="message.role === 'user'" class="user-message">{{ message.content }}</p>
            <template v-else>
              <div class="assistant-name"><ZhixingIcon name="brand" /> AI 客服</div>
              <ul v-if="message.progress.length" class="chat-progress" :aria-live="message.status === 'streaming' ? 'polite' : 'off'" aria-label="处理进度">
                <li v-for="(step, stepIndex) in message.progress" :key="stepIndex">{{ step }}</li>
              </ul>
              <p v-else-if="message.status === 'streaming' && !message.content" class="chat-status" role="status">正在处理你的问题…</p>
              <AssistantMarkdownContent v-if="message.content" :content="message.content" />
              <p v-if="message.status === 'interrupted'" class="chat-status" role="status">回答接收已停止</p>
              <p v-if="message.error" class="chat-error" role="alert">{{ message.error }}</p>
              <a v-if="isAdmin && message.diagnosticUrl" class="diagnostic-link" :href="message.diagnosticUrl"
                target="_blank" rel="noopener noreferrer">查看诊断记录</a>
            </template>
          </article>
        </div>
      </div>

      <div class="composer-row">
        <p v-if="request && !currentStreaming" class="composer-status" role="status">另一条对话正在处理，请稍候。</p>
        <form class="chat-composer" @submit.prevent="submit">
          <textarea ref="textarea" v-model="input" rows="1" maxlength="1000" aria-label="输入你的问题"
            placeholder="输入你的问题..." @keydown="onComposerKeydown" />
          <button v-if="currentStreaming" class="send-button" type="button" aria-label="停止接收" title="停止接收" @click="stop">
            <ZhixingIcon name="stop" />
          </button>
          <button v-else class="send-button" type="submit" aria-label="发送问题" title="发送问题" :disabled="!!request || !input.trim()">
            <ZhixingIcon name="send" />
          </button>
        </form>
      </div>
    </main>
  </div>
</template>

<style scoped src="./aiChat.css"></style>
