<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import ZyIcon from '@/shared/components/ZyIcon.vue'
import { streamSse } from '@/shared/stream/sse'
import { renderMarkdown } from '@/shared/utils/markdown'
import { chatApi, type Citation, type Conversation, type Message } from '../api/chat'

interface ChatMessage extends Message {
  streaming?: boolean
  stages?: string[]
}

const auth = useAuthStore()
const conversations = ref<Conversation[]>([])
const activeId = ref<number | null>(null)
const messages = ref<ChatMessage[]>([])
const question = ref('')
const sending = ref(false)
const stageLabel = ref('')
const listRef = ref<HTMLDivElement>()
const abortController = ref<AbortController | null>(null)

const canSend = computed(() => question.value.trim().length > 0 && !sending.value && activeId.value !== null)

async function loadConversations() {
  try {
    conversations.value = await chatApi.list()
    if (!conversations.value.length) await newConversation()
    else if (activeId.value === null) await selectConversation(conversations.value[0].id)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '会话列表加载失败')
  }
}

async function newConversation() {
  try {
    const { id } = await chatApi.create()
    conversations.value = await chatApi.list()
    await selectConversation(id)
  } catch (e: any) {
    ElMessage.error(e?.message ?? '创建会话失败')
  }
}

async function selectConversation(id: number) {
  activeId.value = id
  stageLabel.value = ''
  try {
    const history = await chatApi.messages(id)
    // 服务端历史里 citations 可能缺失，统一补成空数组，避免渲染时读 length 崩溃
    messages.value = (history ?? []).map((m) => ({ ...m, citations: m.citations ?? [] }))
    await scrollToBottom()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '消息加载失败')
  }
}

async function removeConversation(conversation: Conversation) {
  try {
    await ElMessageBox.confirm(`删除会话「${conversation.title}」？`, '删除会话')
  } catch {
    return
  }
  try {
    await chatApi.remove(conversation.id)
    if (activeId.value === conversation.id) {
      activeId.value = null
      messages.value = []
    }
    await loadConversations()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '删除失败')
  }
}

async function scrollToBottom() {
  await nextTick()
  if (listRef.value) listRef.value.scrollTop = listRef.value.scrollHeight
}

/** 发送问题并消费流式事件。断线时保留已收到的内容，状态明确标注。 */
async function send() {
  if (!canSend.value || activeId.value === null) return
  const text = question.value.trim()
  question.value = ''
  sending.value = true
  stageLabel.value = '正在理解问题'

  const userMessage: ChatMessage = {
    messageId: 'local-user-' + Date.now(), role: 'user', content: text, citations: []
  }
  const assistant: ChatMessage = {
    messageId: 'local-ai-' + Date.now(), role: 'assistant', content: '', citations: [], streaming: true
  }
  messages.value.push(userMessage, assistant)
  await scrollToBottom()

  const clientRequestId = 'req-' + Date.now() + '-' + Math.random().toString(36).slice(2, 8)
  const controller = new AbortController()
  abortController.value = controller

  try {
    await streamSse({
      url: `/api/v1/ai/conversations/${activeId.value}/messages/stream`,
      headers: { 'X-XSRF-TOKEN': readCookie('XSRF-TOKEN') ?? '' },
      signal: controller.signal,
      body: { question: text, clientRequestId },
      onEvent: (event) => {
        if (event.event === 'stage') {
          stageLabel.value = event.data.label ?? ''
        } else if (event.event === 'delta') {
          assistant.content += event.data.text ?? ''
          stageLabel.value = ''
          void scrollToBottom()
        } else if (event.event === 'citation') {
          assistant.citations.push(event.data as Citation)
        } else if (event.event === 'done') {
          assistant.streaming = false
          assistant.messageId = event.data.messageId ?? assistant.messageId
          stageLabel.value = ''
        } else if (event.event === 'error') {
          assistant.streaming = false
          assistant.content ||= '（生成失败）'
          ElMessage.error(event.data.message ?? '回答生成失败')
        }
      }
    })
  } catch (e: any) {
    assistant.streaming = false
    assistant.content ||= '（连接中断，已收到的内容保留）'
    ElMessage.error(e?.message ?? '流式连接失败')
  } finally {
    assistant.streaming = false
    sending.value = false
    stageLabel.value = ''
    abortController.value = null
    void loadConversations()
  }
}

/** 主动中断：通知服务端停止生成，已收到的内容保留在界面上。 */
function stop() {
  abortController.value?.abort()
  abortController.value = null
  sending.value = false
  stageLabel.value = ''
  ElMessage.info('已停止生成')
}

function readCookie(name: string): string | null {
  const match = document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)'))
  return match ? decodeURIComponent(match[1]) : null
}

const suggestions = [
  { icon: 'warn', text: '老人噎食了怎么处理？' },
  { icon: 'bed', text: '卧床老人多久翻身一次？' },
  { icon: 'clipboard', text: '今天还有多少护理任务没完成？' },
  { icon: 'pill', text: '协助老人进食有哪些注意事项？' }
]

function useSuggestion(text: string) {
  question.value = text
}

onMounted(loadConversations)
</script>

<template>
  <div class="page workbench">
    <div class="conv-sidebar panel">
      <div class="sidebar-head">
        <span class="sidebar-title">会话</span>
        <el-button size="small" type="primary" @click="newConversation">
          <ZyIcon name="plus" :size="13" style="margin-right: 4px" />新建
        </el-button>
      </div>
      <div class="conv-list">
        <div v-for="c in conversations" :key="c.id" class="conv-item" :class="{ active: c.id === activeId }"
             @click="selectConversation(c.id)">
          <div class="conv-title">{{ c.title }}</div>
          <div class="conv-meta">
            <span>{{ c.messageCount }} 条消息</span>
            <span class="conv-del" @click.stop="removeConversation(c)">删除</span>
          </div>
        </div>
        <div v-if="!conversations.length" class="conv-empty">还没有会话</div>
      </div>
      <div class="sidebar-foot">
        <ZyIcon name="shield" :size="14" />
        <span>回答仅基于已发布知识与你的权限范围</span>
      </div>
    </div>

    <div class="chat-area panel">
      <div class="chat-head">
        <div class="chat-head-left">
          <span class="assistant-avatar"><ZyIcon name="heart" :size="17" /></span>
          <div>
            <div class="chat-title">护理助手</div>
            <div class="chat-sub">回答基于已发布的护理规范与你有权限查看的业务数据</div>
          </div>
        </div>
        <span class="live-chip" :class="{ on: sending }">
          <i />{{ sending ? '生成中' : '就绪' }}
        </span>
      </div>

      <div ref="listRef" class="chat-list">
        <div v-if="!messages.length" class="chat-empty">
          <div class="empty-hero">
            <span class="empty-art"><ZyIcon name="pulse" :size="24" /></span>
            <div class="empty-title">今天想了解什么？</div>
            <div class="empty-sub">可以问护理规范，也可以问你有权查看的业务数据</div>
          </div>
          <div class="suggestions">
            <button v-for="s in suggestions" :key="s.text" class="suggestion" type="button" @click="useSuggestion(s.text)">
              <span class="suggestion-icon"><ZyIcon :name="s.icon" :size="15" /></span>
              {{ s.text }}
              <ZyIcon name="arrow" :size="14" class="suggestion-arrow" />
            </button>
          </div>
        </div>

        <div v-for="m in messages" :key="m.messageId" class="msg" :class="m.role">
          <div v-if="m.role === 'assistant'" class="msg-avatar"><ZyIcon name="heart" :size="14" /></div>
          <div class="bubble">
            <div v-if="m.role === 'user'" class="msg-text">{{ m.content }}</div>
            <!-- 助手回答可能含 Markdown；经 DOMPurify 清洗后再插入 -->
            <div v-else class="msg-markdown" v-html="renderMarkdown(m.content) + (m.streaming ? '<span class=\'caret\'>▍</span>' : '')"></div>
            <div v-if="m.citations.length" class="citations">
              <div v-for="(c, i) in m.citations" :key="c.chunkId" class="citation">
                <span class="cite-index">{{ i + 1 }}</span>
                <span class="cite-title">{{ c.documentTitle }}</span>
                <span class="cite-section">{{ c.section }}</span>
              </div>
            </div>
          </div>
        </div>

        <div v-if="stageLabel" class="stage-hint">
          <span class="stage-dot" />{{ stageLabel }}…
        </div>
      </div>

      <div class="composer">
        <el-input v-model="question" type="textarea" :rows="2" resize="none" maxlength="2000"
                  placeholder="询问护理规范或业务数据，Enter 发送，Shift+Enter 换行"
                  @keydown.enter.exact.prevent="send" @keydown.shift.enter.stop />
        <div class="composer-actions">
          <el-button v-if="sending" @click="stop">停止</el-button>
          <el-button type="primary" :disabled="!canSend" @click="send">发送</el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.workbench { display: grid; grid-template-columns: 252px 1fr; gap: 16px; height: calc(100vh - 116px); padding-top: 0; }

.conv-sidebar { display: flex; flex-direction: column; overflow: hidden; padding: 8px; }
.sidebar-head {
  display: flex; justify-content: space-between; align-items: center;
  padding: 10px 10px 12px;
}
.sidebar-title { font-weight: 600; font-size: 13px; }
.conv-list { flex: 1; overflow-y: auto; padding: 0 2px; }
.conv-item {
  padding: 10px 11px; border-radius: 14px; cursor: pointer; margin-bottom: 3px;
  transition: background .15s var(--zyyh-ease);
}
.conv-item:hover { background: var(--zyyh-bg-2); }
.conv-item.active { background: var(--zyyh-lilac-soft); }
.conv-item.active .conv-title { font-weight: 600; color: var(--zyyh-lilac-ink); }
.conv-title { font-size: 13px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.conv-meta { display: flex; justify-content: space-between; font-size: 11px; color: var(--zyyh-muted); margin-top: 3px; }
.conv-del { opacity: 0; color: var(--zyyh-danger); transition: opacity .15s; }
.conv-item:hover .conv-del { opacity: 1; }
.conv-empty { color: var(--zyyh-muted); font-size: 12px; text-align: center; padding: 24px 0; }
.sidebar-foot {
  display: flex; gap: 7px; align-items: center; padding: 11px 12px;
  font-size: 10.5px; color: var(--zyyh-muted); line-height: 1.45;
  border-top: 1px solid var(--zyyh-line-soft); margin-top: 6px;
}

.chat-area { display: flex; flex-direction: column; overflow: hidden; }
.chat-head { padding: 16px 20px; display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.chat-head-left { display: flex; align-items: center; gap: 12px; }
.assistant-avatar {
  width: 40px; height: 40px; border-radius: 14px; flex: none;
  display: grid; place-items: center;
  background: linear-gradient(150deg, #dbd5fb 0%, #b7aef4 100%); color: #40379c;
}
.chat-title { font-weight: 650; font-size: 15px; }
.chat-sub { font-size: 11.5px; color: var(--zyyh-muted); margin-top: 2px; }
.live-chip {
  display: inline-flex; align-items: center; gap: 6px;
  font-size: 11px; color: var(--zyyh-muted); background: var(--zyyh-bg-2);
  padding: 5px 11px; border-radius: 999px;
}
.live-chip i { width: 6px; height: 6px; border-radius: 50%; background: var(--zyyh-faint); }
.live-chip.on i { background: #3d9c78; animation: pulse-dot 1.3s ease-in-out infinite; }
@keyframes pulse-dot {
  0%, 100% { box-shadow: 0 0 0 0 rgba(61, 156, 120, .5); }
  50% { box-shadow: 0 0 0 4px rgba(61, 156, 120, 0); }
}

.chat-list {
  flex: 1; overflow-y: auto; padding: 8px 20px 16px;
  display: flex; flex-direction: column; gap: 16px;
  background: linear-gradient(180deg, #fbfaff 0%, #ffffff 30%);
}

.chat-empty { margin: auto; width: min(520px, 100%); text-align: center; }
.empty-hero { display: flex; flex-direction: column; align-items: center; }
.empty-art {
  width: 58px; height: 58px; border-radius: 20px; display: grid; place-items: center;
  background: linear-gradient(155deg, #efeafd, #d9d1fa); color: #5c51b8;
  box-shadow: 0 18px 30px -22px rgba(92, 81, 184, .7);
}
.empty-title { font-size: 17px; font-weight: 650; margin-top: 14px; letter-spacing: -.01em; }
.empty-sub { font-size: 12px; color: var(--zyyh-muted); margin-top: 5px; }
.suggestions { display: grid; gap: 8px; margin-top: 22px; }
.suggestion {
  display: flex; align-items: center; gap: 11px;
  border: 1px solid var(--zyyh-line-soft); background: #fff; border-radius: 16px;
  padding: 11px 14px; font-size: 13px; cursor: pointer; text-align: left;
  color: var(--zyyh-ink); font-family: inherit;
  transition: border-color .15s var(--zyyh-ease), transform .15s var(--zyyh-ease), box-shadow .15s var(--zyyh-ease);
}
.suggestion:hover { border-color: #d8d1f4; transform: translateY(-1px); box-shadow: 0 12px 22px -18px rgba(44, 36, 96, .55); }
.suggestion-icon {
  width: 28px; height: 28px; border-radius: 10px; flex: none;
  display: grid; place-items: center;
  background: var(--zyyh-bg-2); color: var(--zyyh-lilac-ink);
}
.suggestion-arrow { margin-left: auto; color: var(--zyyh-faint); }

.msg { display: flex; gap: 9px; align-items: flex-start; }
.msg.user { justify-content: flex-end; }
.msg-avatar {
  width: 28px; height: 28px; border-radius: 9px; flex: none; margin-top: 2px;
  display: grid; place-items: center;
  background: var(--zyyh-lilac-soft); color: var(--zyyh-lilac-ink);
}
.bubble {
  max-width: 74%; padding: 11px 15px; border-radius: 18px 18px 18px 6px;
  background: #f5f3fb; font-size: 13.5px; line-height: 1.7; color: var(--zyyh-ink-2);
}
.msg.user .bubble {
  background: linear-gradient(150deg, #2b2836 0%, #17161c 100%);
  color: #fff; border-radius: 18px 18px 6px 18px;
}
.msg-text { white-space: pre-wrap; word-break: break-word; }
.msg-markdown :deep(h1), .msg-markdown :deep(h2), .msg-markdown :deep(h3) { font-size: 14.5px; margin: 10px 0 6px; color: var(--zyyh-ink); }
.msg-markdown :deep(ul), .msg-markdown :deep(ol) { margin: 6px 0; padding-left: 20px; }
.msg-markdown :deep(li) { margin: 3px 0; }
.msg-markdown :deep(p) { margin: 6px 0; }
.msg-markdown :deep(p:first-child) { margin-top: 0; }
.msg-markdown :deep(p:last-child) { margin-bottom: 0; }
.msg-markdown :deep(code) { background: rgba(94, 85, 214, .1); color: var(--zyyh-primary); padding: 1px 5px; border-radius: 5px; font-size: 12.5px; }
.msg-markdown :deep(strong) { font-weight: 650; color: var(--zyyh-ink); }
.caret { color: var(--zyyh-primary); animation: blink 1s step-end infinite; }
@keyframes blink { 50% { opacity: 0; } }

.citations { margin-top: 11px; border-top: 1px solid rgba(94, 85, 214, .12); padding-top: 9px; display: grid; gap: 5px; }
.citation { font-size: 11.5px; color: var(--zyyh-muted); display: flex; align-items: center; gap: 7px; }
.cite-index {
  width: 16px; height: 16px; border-radius: 6px; flex: none;
  display: grid; place-items: center; font-size: 10px; font-weight: 600;
  background: var(--zyyh-lilac-soft); color: var(--zyyh-lilac-ink);
}
.cite-title { color: var(--zyyh-ink-2); }
.cite-section::before { content: '·'; margin-right: 6px; color: var(--zyyh-faint); }

.stage-hint { display: flex; align-items: center; gap: 8px; color: var(--zyyh-muted); font-size: 12px; padding: 2px 0 0 37px; }
.stage-dot { width: 6px; height: 6px; border-radius: 50%; background: var(--zyyh-primary); animation: blink 1.2s ease-in-out infinite; }

.composer {
  border-top: 1px solid var(--zyyh-line-soft);
  padding: 12px 16px 14px; display: flex; gap: 10px; align-items: flex-end;
  background: #fff;
}
.composer :deep(.el-textarea) { flex: 1; }
.composer :deep(.el-textarea__inner) { background: var(--zyyh-bg-2); border-radius: 16px; }
.composer-actions { display: flex; gap: 6px; }

@media (max-width: 900px) {
  .workbench { grid-template-columns: 1fr; height: auto; }
  .conv-sidebar { display: none; }
  .chat-area { height: calc(100vh - 140px); }
  .bubble { max-width: 86%; }
}
</style>
