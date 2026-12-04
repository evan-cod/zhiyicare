import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, type App } from 'vue'
import { createPinia } from 'pinia'
import { useAuthStore, type Me } from '@/stores/auth'
import type { Conversation, Message } from '@/features/ai-workbench/api/chat'
import { useAiChat } from '@/features/ai-workbench/composables/useAiChat'

const mocks = vi.hoisted(() => ({
  assistant: vi.fn(),
  list: vi.fn(),
  create: vi.fn(),
  messages: vi.fn(),
  remove: vi.fn(),
  recover: vi.fn(),
  csrf: vi.fn(),
  stream: vi.fn(),
  scroll: vi.fn()
}))

vi.mock('@/features/ai-workbench/api/chat', () => ({
  chatApi: {
    assistant: mocks.assistant,
    list: mocks.list,
    create: mocks.create,
    messages: mocks.messages,
    remove: mocks.remove
  }
}))
vi.mock('@/shared/api/http', () => ({
  csrfHeaders: mocks.csrf,
  http: { get: mocks.recover }
}))
vi.mock('@/shared/stream/sse', () => ({ streamSse: mocks.stream }))

function conversation(id: number, title = `会话 ${id}`): Conversation {
  return { id, title, messageCount: 1, updatedAt: `2026-12-0${id}T08:00:00` }
}

function assistantMessage(messageId: string, content: string): Message {
  return {
    messageId,
    role: 'assistant',
    content,
    citations: [],
    answerSource: 'GENERAL',
    retrievalStatus: 'EMPTY',
    warnings: []
  }
}

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason: unknown) => void
  const promise = new Promise<T>((done, fail) => {
    resolve = done
    reject = fail
  })
  return { promise, resolve, reject }
}

async function flush() {
  for (let index = 0; index < 8; index += 1) {
    await Promise.resolve()
    await nextTick()
  }
}

type ChatState = ReturnType<typeof useAiChat>
const mounted: Array<{ app: App; root: HTMLElement }> = []

function mountChat() {
  const pinia = createPinia()
  const auth = useAuthStore(pinia)
  auth.me = {
    id: 7,
    username: 'chat-test',
    displayName: '测试护理员',
    roles: ['SUPERVISOR'],
    permissions: ['ai:chat', 'knowledge:read']
  } satisfies Me

  let state!: ChatState
  const Host = defineComponent({
    setup() {
      state = useAiChat({ scrollToBottom: mocks.scroll })
      return () => h('div')
    }
  })
  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(Host)
  app.use(pinia)
  app.mount(root)
  const record = { app, root }
  mounted.push(record)

  return {
    state,
    unmount() {
      const index = mounted.indexOf(record)
      if (index >= 0) mounted.splice(index, 1)
      app.unmount()
      root.remove()
    }
  }
}

beforeEach(() => {
  vi.resetAllMocks()
  mocks.assistant.mockResolvedValue({ name: '智颐护理助手', description: '护理问答', model: 'synthetic-model' })
  mocks.list.mockResolvedValue([])
  mocks.create.mockResolvedValue({ id: 99 })
  mocks.messages.mockResolvedValue([])
  mocks.remove.mockResolvedValue(undefined)
  mocks.recover.mockResolvedValue({ status: 'INTERRUPTED', messageId: null })
  mocks.csrf.mockReturnValue({ 'X-XSRF-TOKEN': 'synthetic-csrf' })
  mocks.stream.mockResolvedValue(undefined)
})

afterEach(() => {
  vi.useRealTimers()
  while (mounted.length) {
    const { app, root } = mounted.pop()!
    app.unmount()
    root.remove()
  }
})

describe('useAiChat 会话初始化与竞态', () => {
  it('加载助手资料并自动选择最近会话，历史来源字段保持兼容', async () => {
    mocks.list.mockResolvedValue([conversation(2), conversation(1)])
    mocks.messages.mockResolvedValue([{ ...assistantMessage('history', '既往回答'), citations: null }])
    const { state } = mountChat()
    await flush()

    expect(mocks.assistant).toHaveBeenCalledTimes(1)
    expect(state.profile.value?.model).toBe('synthetic-model')
    expect(state.activeId.value).toBe(2)
    expect(state.messages.value[0].citations).toEqual([])
    expect(state.scopeLabel.value).toBe('全机构视角')
    expect(mocks.scroll).toHaveBeenCalled()
  })

  it('初始化列表未返回时新建问答，不会被慢列表重新选中旧会话', async () => {
    const pending = deferred<Conversation[]>()
    mocks.list.mockReturnValue(pending.promise)
    const { state } = mountChat()

    state.newConversation()
    state.question.value = '保留这条新问题'
    pending.resolve([conversation(1)])
    await flush()

    expect(state.activeId.value).toBeNull()
    expect(state.question.value).toBe('保留这条新问题')
    expect(mocks.messages).not.toHaveBeenCalled()
  })

  it('慢历史响应不能覆盖用户后来选择的会话', async () => {
    const first = deferred<Message[]>()
    mocks.list.mockResolvedValue([conversation(1), conversation(2)])
    mocks.messages.mockImplementation((id: number) =>
      id === 1 ? first.promise : Promise.resolve([assistantMessage('second', '第二个会话')])
    )
    const { state } = mountChat()
    await flush()
    expect(mocks.messages).toHaveBeenCalledWith(1)

    await state.selectConversation(2)
    first.resolve([assistantMessage('first', '过期的第一个会话')])
    await flush()

    expect(state.activeId.value).toBe(2)
    expect(state.messages.value.map((message) => message.content)).toEqual(['第二个会话'])
    expect(state.loadingHistory.value).toBe(false)
  })
})

describe('useAiChat 流式编排', () => {
  it('复用请求标识并处理阶段、序列去重、引用和完成元数据', async () => {
    mocks.list.mockResolvedValue([conversation(1)])
    const citation = {
      documentId: 3,
      documentTitle: '合成护理文档',
      documentVersion: 2,
      section: '翻身',
      chunkId: 'chunk-1',
      snippet: '合成护理片段',
      sourceIndex: 1
    }
    mocks.stream.mockImplementation(async ({ onEvent }) => {
      onEvent({ event: 'stage', data: { label: '正在检索护理文档' } })
      onEvent({ event: 'delta', data: { sequence: 1, text: '先评估' } })
      onEvent({ event: 'delta', data: { sequence: 1, text: '重复片段' } })
      onEvent({ event: 'delta', data: { sequence: 2, text: '，再翻身。' } })
      onEvent({ event: 'citation', data: citation })
      onEvent({
        event: 'done',
        data: { answerSource: 'DOCUMENT', retrievalStatus: 'MATCHED', warnings: ['合成警告'] }
      })
    })
    const { state } = mountChat()
    await flush()
    state.question.value = '  如何协助翻身？  '
    await state.send()
    await flush()

    const call = mocks.stream.mock.calls[0][0]
    expect(call.url).toBe('/api/v1/ai/conversations/1/messages/stream')
    expect(call.headers).toEqual({ 'X-XSRF-TOKEN': 'synthetic-csrf' })
    expect(call.body.question).toBe('如何协助翻身？')
    expect(call.body.clientRequestId).toBeTruthy()
    expect(state.messages.value[0].messageId).toBe(`${call.body.clientRequestId}-user`)
    expect(state.messages.value[1]).toMatchObject({
      messageId: call.body.clientRequestId,
      content: '先评估，再翻身。',
      citations: [citation],
      answerSource: 'DOCUMENT',
      retrievalStatus: 'MATCHED',
      warnings: ['合成警告'],
      streaming: false
    })
    expect(state.question.value).toBe('')
    expect(state.stageLabel.value).toBe('')
    expect(state.sending.value).toBe(false)
    expect(mocks.recover).not.toHaveBeenCalled()
  })

  it('停止后保留部分回答，立即追问仅重试明确的 CONVERSATION_BUSY', async () => {
    vi.useFakeTimers()
    mocks.list.mockResolvedValue([conversation(1)])
    mocks.stream
      .mockImplementationOnce(({ signal, onEvent }) => {
        onEvent({ event: 'delta', data: { sequence: 1, text: '已收到的部分内容' } })
        return new Promise<void>((_resolve, reject) => {
          signal.addEventListener('abort', () => reject(new DOMException('Aborted', 'AbortError')), { once: true })
        })
      })
      .mockImplementationOnce(async ({ onEvent }) => {
        onEvent({ event: 'error', data: { code: 'CONVERSATION_BUSY', message: '上一条正在结束' } })
      })
      .mockImplementationOnce(async ({ onEvent }) => {
        onEvent({ event: 'delta', data: { sequence: 1, text: '第二条回答' } })
        onEvent({ event: 'done', data: { answerSource: 'ASSISTANT', retrievalStatus: 'NOT_REQUESTED' } })
      })

    const { state } = mountChat()
    await flush()
    state.question.value = '第一条问题'
    const firstSend = state.send()
    await flush()
    state.stop()
    await firstSend
    await flush()

    expect(state.messages.value[1].content).toBe('已收到的部分内容')
    expect(state.messages.value[1].status).toBe('已停止生成')
    expect(state.sending.value).toBe(false)

    state.question.value = '停止后立即追问'
    const secondSend = state.send()
    await flush()
    expect(mocks.stream).toHaveBeenCalledTimes(2)
    expect(state.messages.value.at(-1)?.status).toBe('正在结束上一条回答…')

    await vi.advanceTimersByTimeAsync(500)
    await secondSend
    await flush()

    expect(mocks.stream).toHaveBeenCalledTimes(3)
    const retryBody = mocks.stream.mock.calls[1][0].body
    const resumedBody = mocks.stream.mock.calls[2][0].body
    expect(resumedBody.clientRequestId).toBe(retryBody.clientRequestId)
    expect(resumedBody.question).toBe('停止后立即追问')
    expect(state.messages.value.at(-1)).toMatchObject({ content: '第二条回答', streaming: false })
    expect(state.messages.value.at(-1)?.status).toBeUndefined()
    expect(mocks.recover).not.toHaveBeenCalled()
  })

  it('未停止时收到 CONVERSATION_BUSY 不自动重试', async () => {
    mocks.list.mockResolvedValue([conversation(1)])
    mocks.stream.mockImplementation(async ({ onEvent }) => {
      onEvent({ event: 'error', data: { code: 'CONVERSATION_BUSY', message: '该会话正在生成' } })
    })
    const { state } = mountChat()
    await flush()
    state.question.value = '并发问题'
    await state.send()

    expect(mocks.stream).toHaveBeenCalledTimes(1)
    expect(state.messages.value.at(-1)?.status).toBe('该会话正在生成')
    expect(mocks.recover).not.toHaveBeenCalled()
  })
})

describe('useAiChat 断线恢复', () => {
  it('连接提前结束时查询最终请求并采用已保存回答，不重复提交', async () => {
    mocks.list.mockResolvedValue([conversation(1)])
    const saved = {
      ...assistantMessage('saved-answer', '服务端保存的完整回答'),
      answerSource: 'DOCUMENT' as const,
      retrievalStatus: 'MATCHED' as const,
      citations: [
        {
          documentId: 1,
          documentTitle: '合成文档',
          documentVersion: 1,
          section: '护理',
          chunkId: 'saved-citation',
          snippet: '合成片段',
          sourceIndex: 1
        }
      ]
    }
    mocks.messages.mockResolvedValueOnce([]).mockResolvedValueOnce([saved])
    mocks.recover.mockResolvedValue({ status: 'COMPLETED', messageId: 'saved-answer' })
    mocks.stream.mockImplementation(async ({ onEvent, body }) => {
      onEvent({ event: 'delta', data: { sequence: 1, text: '只收到一半' } })
      expect(body.clientRequestId).toBeTruthy()
    })
    const { state } = mountChat()
    await flush()
    state.question.value = '断线问题'
    await state.send()
    await flush()

    const requestId = mocks.stream.mock.calls[0][0].body.clientRequestId
    expect(mocks.recover).toHaveBeenCalledWith(`/ai/conversations/1/requests/${requestId}`)
    expect(mocks.stream).toHaveBeenCalledTimes(1)
    expect(state.messages.value.at(-1)).toMatchObject({
      content: '服务端保存的完整回答',
      citations: saved.citations,
      answerSource: 'DOCUMENT',
      retrievalStatus: 'MATCHED',
      streaming: false
    })
    expect(state.messages.value.at(-1)?.status).toBeUndefined()
  })

  it('最终状态仍中断时保留部分正文并明确提示', async () => {
    mocks.list.mockResolvedValue([conversation(1)])
    mocks.recover.mockResolvedValue({ status: 'INTERRUPTED', messageId: null })
    mocks.stream.mockImplementation(async ({ onEvent }) => {
      onEvent({ event: 'delta', data: { sequence: 1, text: '保留这些内容' } })
    })
    const { state } = mountChat()
    await flush()
    state.question.value = '会中断的问题'
    await state.send()

    expect(state.messages.value.at(-1)?.content).toBe('保留这些内容')
    expect(state.messages.value.at(-1)?.status).toBe('连接提前结束，已收到的内容已保留')
    expect(mocks.recover).toHaveBeenCalledTimes(1)
    expect(mocks.stream).toHaveBeenCalledTimes(1)
  })
})
