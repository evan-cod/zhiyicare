import { computed, nextTick, onMounted, onScopeDispose, ref } from 'vue'
import { csrfHeaders, http } from '@/shared/api/http'
import { streamSse } from '@/shared/stream/sse'
import { useAuthStore } from '@/stores/auth'
import { chatApi, type AssistantProfile, type Citation, type Conversation, type Message } from '../api/chat'

export interface ChatMessage extends Message {
  streaming?: boolean
  status?: string
}

interface ChatRequestState {
  status: 'RUNNING' | 'COMPLETED' | 'INTERRUPTED' | string
  messageId?: string | null
}

interface AiChatOptions {
  scrollToBottom?: () => void
}

function errorMessage(error: unknown, fallback: string): string {
  return error instanceof Error ? error.message : fallback
}

/**
 * 护理问答的会话与流式编排。展示层只绑定这里的状态，不复制请求竞态、
 * 序列去重、停止后的立即追问或断线恢复规则。
 */
export function useAiChat(options: AiChatOptions = {}) {
  const auth = useAuthStore()
  const profile = ref<AssistantProfile | null>(null)
  const conversations = ref<Conversation[]>([])
  const activeId = ref<number | null>(null)
  const messages = ref<ChatMessage[]>([])
  const question = ref('')
  const sending = ref(false)
  const loadingHistory = ref(false)
  const stageLabel = ref('')
  const conversationError = ref('')
  const actionError = ref('')

  const showWelcome = computed(() => !loadingHistory.value && !messages.value.length)
  const currentTitle = computed(() => conversations.value.find(({ id }) => id === activeId.value)?.title)
  const scopeLabel = computed(() => (auth.isSupervisor ? '全机构视角' : '本人负责范围'))

  let selection = 0
  let abortController: AbortController | null = null
  let stoppedConversation: number | null = null

  async function refreshConversations() {
    try {
      conversations.value = await chatApi.list()
      conversationError.value = ''
    } catch (error) {
      conversationError.value = errorMessage(error, '会话列表加载失败')
    }
  }

  async function initialize() {
    const initialSelection = selection
    await refreshConversations()
    if (selection === initialSelection && !sending.value && !question.value && conversations.value.length) {
      await selectConversation(conversations.value[0].id)
    }
  }

  function switchConversation(id: number | null) {
    selection += 1
    abortController?.abort()
    abortController = null
    sending.value = false
    loadingHistory.value = false
    stageLabel.value = ''
    activeId.value = id
    messages.value = []
    question.value = ''
    actionError.value = ''
  }

  function newConversation() {
    switchConversation(null)
  }

  async function selectConversation(id: number) {
    if (activeId.value === id) return
    switchConversation(id)
    const selected = selection
    loadingHistory.value = true
    try {
      const history = await chatApi.messages(id)
      if (selected !== selection) return
      messages.value = history.map((message) => ({ ...message, citations: message.citations ?? [] }))
      await nextTick()
      if (selected === selection) options.scrollToBottom?.()
    } catch (error) {
      if (selected === selection) actionError.value = errorMessage(error, '消息加载失败')
    } finally {
      if (selected === selection) loadingHistory.value = false
    }
  }

  async function removeConversation(conversation: Conversation) {
    try {
      await chatApi.remove(conversation.id)
      if (activeId.value === conversation.id) switchConversation(null)
      await refreshConversations()
    } catch (error) {
      actionError.value = errorMessage(error, '删除失败')
    }
  }

  function pickSuggestion(text: string) {
    question.value = text
  }

  /** 查询服务端已持久化的最终结果；绝不通过重放 SSE 或重新提交来恢复。 */
  async function recoverDisconnectedReply(
    conversationId: number,
    clientRequestId: string,
    reply: ChatMessage,
    controller: AbortController
  ): Promise<boolean> {
    try {
      const request = await http.get<ChatRequestState>(
        `/ai/conversations/${conversationId}/requests/${encodeURIComponent(clientRequestId)}`
      )
      if (abortController !== controller || controller.signal.aborted) return false
      if (request.status !== 'COMPLETED' || !request.messageId) return false

      const history = await chatApi.messages(conversationId)
      if (abortController !== controller || controller.signal.aborted) return false
      const saved =
        history.find((message) => message.messageId === request.messageId) ??
        history.filter((message) => message.role === 'assistant').at(-1)
      if (!saved) return false

      reply.content = saved.content
      reply.citations = saved.citations ?? []
      reply.answerSource = saved.answerSource
      reply.retrievalStatus = saved.retrievalStatus
      reply.warnings = saved.warnings ?? []
      reply.status = undefined
      return true
    } catch {
      // 查询失败时保留已经收到的正文，并用原来的中断提示说明结果未确认。
      return false
    }
  }

  async function send() {
    const text = question.value.trim()
    if (sending.value || loadingHistory.value || !text) return
    actionError.value = ''
    const controller = new AbortController()
    abortController = controller
    sending.value = true
    stageLabel.value = '正在理解问题'
    let assistant: ChatMessage | undefined
    let conversationId = activeId.value
    let clientRequestId = ''
    let terminal = false

    try {
      if (conversationId === null) {
        const { id } = await chatApi.create(Array.from(text.replace(/\s+/g, ' ')).slice(0, 36).join(''))
        if (abortController !== controller) return
        activeId.value = id
        conversationId = id
        void refreshConversations()
      }
      if (controller.signal.aborted) return
      if (question.value.trim() === text) question.value = ''
      clientRequestId = globalThis.crypto?.randomUUID?.() ?? `req-${Date.now()}-${Math.random().toString(36).slice(2)}`
      messages.value.push(
        { messageId: clientRequestId + '-user', role: 'user', content: text, citations: [] },
        { messageId: clientRequestId, role: 'assistant', content: '', citations: [], streaming: true }
      )
      const reply = messages.value[messages.value.length - 1]
      assistant = reply
      await nextTick()
      if (abortController !== controller) return
      options.scrollToBottom?.()

      let lastSequence = 0
      const waitForStop = stoppedConversation === conversationId
      let busy = false
      const readReply = () =>
        streamSse({
          url: `/api/v1/ai/conversations/${conversationId}/messages/stream`,
          headers: csrfHeaders(),
          signal: controller.signal,
          body: { question: text, clientRequestId },
          onEvent: ({ event, data }) => {
            if (terminal || abortController !== controller || controller.signal.aborted) return
            if (event === 'stage') {
              stageLabel.value = data.label ?? ''
            } else if (event === 'delta') {
              if (typeof data.sequence === 'number') {
                if (data.sequence <= lastSequence) return
                lastSequence = data.sequence
              }
              reply.content += data.text ?? ''
              stageLabel.value = ''
            } else if (event === 'citation') {
              reply.citations.push(data as Citation)
            } else if (event === 'done') {
              terminal = true
              reply.answerSource = data.answerSource
              reply.retrievalStatus = data.retrievalStatus
              reply.warnings = data.warnings ?? []
              reply.streaming = false
              stageLabel.value = ''
            } else if (event === 'error') {
              busy = data.code === 'CONVERSATION_BUSY'
              terminal = true
              reply.status = busy && waitForStop ? '正在结束上一条回答…' : (data.message ?? '回答生成失败，请重试')
            }
          }
        })

      await readReply()
      for (let attempt = 0; busy && waitForStop && !controller.signal.aborted && attempt < 6; attempt += 1) {
        await new Promise((resolve) => setTimeout(resolve, 500))
        if (controller.signal.aborted) break
        terminal = false
        busy = false
        reply.status = undefined
        await readReply()
      }
      if (busy && waitForStop) reply.status = '上一条回答还在结束，请稍后再试'
      if (!controller.signal.aborted && stoppedConversation === conversationId) stoppedConversation = null
      if (!terminal && !controller.signal.aborted && conversationId !== null) {
        const recovered = await recoverDisconnectedReply(conversationId, clientRequestId, reply, controller)
        if (!recovered && abortController === controller && !controller.signal.aborted) {
          reply.status = '连接提前结束，已收到的内容已保留'
        }
      }
    } catch (error) {
      if (abortController !== controller) return
      if (assistant) {
        if (controller.signal.aborted) {
          assistant.status = '已停止生成'
        } else {
          const recovered =
            !terminal && conversationId !== null && clientRequestId
              ? await recoverDisconnectedReply(conversationId, clientRequestId, assistant, controller)
              : false
          if (!recovered && abortController === controller) {
            assistant.status = assistant.content
              ? '连接中断，已收到的内容已保留'
              : errorMessage(error, '回答生成失败，请重试')
          }
        }
      } else if (!controller.signal.aborted) {
        actionError.value = errorMessage(error, '创建会话失败')
      }
    } finally {
      if (abortController === controller) {
        if (assistant) {
          assistant.streaming = false
          if (controller.signal.aborted) assistant.status = '已停止生成'
        }
        sending.value = false
        stageLabel.value = ''
        abortController = null
        if (activeId.value !== null) void refreshConversations()
      }
    }
  }

  function stop() {
    stoppedConversation = activeId.value
    abortController?.abort()
  }

  onMounted(() => {
    void initialize()
    void chatApi
      .assistant()
      .then((result) => {
        profile.value = result
      })
      .catch(() => {})
  })

  onScopeDispose(() => {
    selection += 1
    abortController?.abort()
    abortController = null
  })

  return {
    profile,
    conversations,
    activeId,
    messages,
    question,
    sending,
    loadingHistory,
    stageLabel,
    conversationError,
    actionError,
    showWelcome,
    currentTitle,
    scopeLabel,
    initialize,
    refreshConversations,
    newConversation,
    selectConversation,
    removeConversation,
    pickSuggestion,
    send,
    stop
  }
}
