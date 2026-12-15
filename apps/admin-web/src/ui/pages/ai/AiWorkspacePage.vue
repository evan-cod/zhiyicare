<script setup lang="ts">
/* global Element */
import { computed, nextTick, onMounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { useAiChat } from '@/features/ai-workbench/composables/useAiChat'
import type { Conversation } from '@/features/ai-workbench/api/chat'
import { formatDateTime } from '@/shared/types'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiDrawer from '@/ui/components/UiDrawer.vue'
import AiComposer from './components/AiComposer.vue'
import AiTranscript from './components/AiTranscript.vue'
const auth = useAuthStore()
const transcript = ref<InstanceType<typeof AiTranscript>>()
const composer = ref<InstanceType<typeof AiComposer>>()
const {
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
  refreshConversations,
  newConversation,
  selectConversation,
  removeConversation,
  pickSuggestion,
  send,
  stop
} = useAiChat({ scrollToBottom: () => transcript.value?.scrollToBottom() })
// Enter on a fresh question; saved conversations remain available in the history drawer.
onMounted(newConversation)
const welcomeVisible = computed(() => showWelcome.value && !sending.value)
const historyOpen = ref(false)
let focusAfterHistoryClose = false
const historyQuery = ref('')
const filteredConversations = computed(() =>
  conversations.value.filter((item) => item.title?.includes(historyQuery.value.trim()))
)
const displayName = computed(() => auth.me?.displayName || '护理伙伴')
const suggestions = [
  {
    icon: 'book',
    title: '护理知识',
    description: '把护理规范，变成清晰步骤',
    question: '老人日常口腔护理有哪些操作步骤与注意事项？'
  },
  { icon: 'user', title: '老人档案', description: '了解你负责的每一位老人', question: '我可以查询哪些老人档案信息？' },
  {
    icon: 'clipboard',
    title: '今日照护',
    description: '查看任务，做好工作安排',
    question: '请帮我查看今天的护理任务情况。'
  },
  {
    icon: 'file',
    title: '交班准备',
    description: '梳理记录，交接更有条理',
    question: '护理交班应重点记录和交接哪些内容？'
  }
]
async function selectHistory(id: number) {
  historyOpen.value = false
  await selectConversation(id)
}
async function remove(item: Conversation) {
  if (window.confirm(`删除对话「${item.title || '未命名对话'}」？`)) await removeConversation(item)
}
async function focusComposer() {
  await nextTick()
  await nextTick()
  composer.value?.focusInput()
}
function startNew() {
  focusAfterHistoryClose = historyOpen.value
  historyOpen.value = false
  newConversation()
  if (!focusAfterHistoryClose) void focusComposer()
}
function openHistory() {
  focusAfterHistoryClose = false
  historyOpen.value = true
}
function afterHistoryClose() {
  if (!focusAfterHistoryClose) return
  focusAfterHistoryClose = false
  void focusComposer()
}
function chooseSuggestion(text: string) {
  pickSuggestion(text)
  void focusComposer()
}
function enableEnteringItem(element: Element) {
  element.removeAttribute('inert')
}
function disableLeavingItem(element: Element) {
  element.setAttribute('inert', '')
}
function retry(text: string) {
  if (!sending.value) {
    question.value = text
    void send()
  }
}
</script>

<template>
  <section class="ai-workspace" :class="{ 'has-messages': !welcomeVisible }">
    <header class="ai-topbar">
      <div class="ai-brand">
        <span class="ai-brand-mark"><UiIcon name="sparkles" :size="22" /></span
        ><span
          >智颐 <b>AI</b><small>{{ scopeLabel }}</small></span
        >
      </div>
      <div class="ai-actions">
        <button type="button" aria-label="新对话" @click="startNew"><UiIcon name="plus" :size="16" /> 新对话</button
        ><button type="button" aria-label="对话记录" @click="openHistory">
          <UiIcon name="history" :size="16" /> 对话记录
        </button>
      </div>
    </header>
    <div class="ai-center">
      <div class="ai-stage">
        <div
          class="ai-welcome"
          :class="{ visible: welcomeVisible }"
          :inert="!welcomeVisible"
          :aria-hidden="!welcomeVisible"
        >
          <p class="ai-overline">YOUR CARE COMPANION</p>
          <h1><span>你好，</span>{{ displayName }}</h1>
          <p>把繁琐留给我，把时间留给照护。<br />从护理知识到日常工作，我们一起理清每一步。</p>
        </div>
        <div
          class="conversation-region"
          :class="{ visible: !welcomeVisible }"
          :inert="welcomeVisible"
          :aria-hidden="welcomeVisible"
        >
          <div class="conversation-heading">
            <h1>{{ currentTitle || '新的对话' }}</h1>
            <span>{{ profile?.model || '智颐护理助手' }}</span>
          </div>
          <AiTranscript
            ref="transcript"
            :messages="messages"
            :loading="loadingHistory"
            :stage-label="stageLabel"
            @retry="retry"
          />
        </div>
      </div>
      <p v-if="actionError" class="error-state" role="alert">{{ actionError }}</p>
      <AiComposer
        ref="composer"
        v-model="question"
        :sending="sending"
        :disabled="loadingHistory"
        :welcome="welcomeVisible"
        :model="profile?.model"
        @send="send"
        @stop="stop"
      />
      <div
        class="ai-reveal"
        :class="{ 'is-open': welcomeVisible }"
        :inert="!welcomeVisible"
        :aria-hidden="!welcomeVisible"
      >
        <div class="ai-reveal-content suggestions-content">
          <div class="ai-suggestions">
            <button
              v-for="suggestion in suggestions"
              :key="suggestion.title"
              type="button"
              @click="chooseSuggestion(suggestion.question)"
            >
              <span class="suggestion-symbol"><UiIcon :name="suggestion.icon" :size="22" /></span>
              <UiIcon class="suggestion-arrow" name="arrow-up-right" :size="17" />
              <strong>{{ suggestion.title }}</strong><span>{{ suggestion.description }}</span>
            </button>
          </div>
        </div>
      </div>
    </div>
    <UiDrawer :open="historyOpen" title="对话记录" @close="historyOpen = false" @after-close="afterHistoryClose">
      <div class="history-tools">
        <input v-model="historyQuery" type="search" placeholder="搜索历史对话" aria-label="搜索历史对话" /><button
          class="btn soft"
          type="button"
          @click="startNew"
        >
          <UiIcon name="plus" :size="16" /> 开始新对话
        </button>
      </div>
      <p v-if="conversationError" class="error-state">
        {{ conversationError }}<button class="btn small" @click="refreshConversations">重新加载</button>
      </p>
      <div v-if="!filteredConversations.length" class="empty-state">暂无对话记录</div>
      <TransitionGroup
        name="ai-history"
        tag="div"
        class="history-list"
        @before-leave="disableLeavingItem"
        @before-enter="enableEnteringItem"
      >
        <div
          v-for="item in filteredConversations"
          :key="item.id"
          class="history-item"
          :class="{ selected: item.id === activeId }"
        >
          <button class="history-select" type="button" @click="selectHistory(item.id)">
            <strong>{{ item.title || '未命名对话' }}</strong><span
              >{{ formatDateTime(item.updatedAt) }} · {{ item.messageCount }} 条消息</span
            ></button
          ><button class="btn icon-btn" type="button" :aria-label="`删除${item.title}`" @click="remove(item)">
            <UiIcon name="trash" :size="16" />
          </button>
        </div>
      </TransitionGroup>
    </UiDrawer>
  </section>
</template>

<style scoped>
.ai-workspace {
  position: relative;
  height: 100%;
  min-height: 0;
  --ui-ai-dock-duration: 520ms;
  display: flex;
  flex-direction: column;
  border-radius: 30px;
  padding: 22px 30px 14px;
  overflow: hidden;
  background:
    radial-gradient(ellipse at 88% 62%, #e4e0f4 0, transparent 57%),
    radial-gradient(ellipse at 23% 57%, #dceef6 0, transparent 54%),
    radial-gradient(ellipse at 65% 0, #f8f5e8 0, transparent 55%), #f0f3f3;
  color: var(--ui-ink);
}
.ai-topbar {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 15px;
}
.ai-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 16px;
}
.ai-brand b {
  font-size: 12px;
  padding: 2px 5px;
  border-radius: 4px;
  background: #151515;
  color: #fff;
  margin-left: 4px;
}
.ai-brand small {
  display: block;
  font-size: 12px;
  color: var(--ui-muted);
  margin-top: 4px;
}
.ai-brand-mark {
  width: 43px;
  height: 43px;
  display: grid;
  place-items: center;
  border: 1px solid #ffffffc9;
  background: #ffffff75;
  border-radius: 50%;
}
.ai-actions {
  display: flex;
  gap: 9px;
}
.ai-actions button {
  display: flex;
  align-items: center;
  gap: 7px;
  background: #ffffff75;
  border: 1px solid #ffffff;
  border-radius: 22px;
  padding: 10px 16px;
  font: inherit;
  font-size: 12px;
  cursor: pointer;
  color: var(--ui-muted);
  transition:
    background var(--ui-motion-fast) var(--ui-ease-out),
    transform var(--ui-motion-fast) var(--ui-ease-out);
}
.ai-actions button:active {
  transform: scale(0.97);
}
.ai-actions button:hover {
  background: white;
}
.ai-center {
  width: 100%;
  max-width: 940px;
  margin: 0 auto;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.ai-center > :not(.ai-stage) {
  flex-shrink: 0;
}
.ai-stage {
  position: relative;
  flex: 1;
  min-height: 0;
}
.ai-welcome,
.conversation-region {
  position: absolute;
  inset: 0;
  min-height: 0;
  opacity: 0;
  visibility: hidden;
  pointer-events: none;
  transform: translateY(12px);
  transition:
    opacity 220ms var(--ui-ease-out),
    transform 420ms var(--ui-ease-out),
    visibility 0s 220ms;
}
.ai-welcome.visible,
.conversation-region.visible {
  opacity: 1;
  visibility: visible;
  pointer-events: auto;
  transform: none;
  transition-delay: 100ms, 0s, 0s;
}
.ai-welcome {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
  padding: 16px 0 24px;
}
.conversation-region {
  /* Keep the reading viewport in its own layout box throughout docking. */
  transform: none;
  display: flex;
  flex-direction: column;
}
.ai-reveal {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transition:
    grid-template-rows var(--ui-ai-dock-duration) var(--ui-ease-out),
    opacity 180ms var(--ui-ease-out);
}
.ai-reveal.is-open {
  grid-template-rows: 1fr;
  opacity: 1;
}
.ai-reveal-content {
  min-height: 0;
  overflow: hidden;
}
.ai-reveal:not(.is-open) {
  pointer-events: none;
}
.suggestions-content {
  padding-inline: 5px;
  margin-inline: -5px;
}
.ai-overline {
  letter-spacing: 3px;
  font-size: 12px !important;
  color: var(--ui-muted) !important;
  margin-bottom: 18px !important;
}
.ai-welcome h1 {
  font-size: clamp(32px, 3.7vw, 51px);
  font-weight: 700;
  line-height: 1.2;
  letter-spacing: -1.8px;
  margin: 0 0 20px;
}
.ai-welcome h1 span {
  color: var(--ui-muted);
  font-weight: 700;
}
.ai-welcome > p:last-child {
  font-size: 13px;
  color: var(--ui-muted);
  line-height: 1.9;
  margin: 0;
}
.ai-suggestions {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-top: 20px;
  margin-bottom: 6px;
}
.ai-suggestions button {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  text-align: left;
  border: 1px solid #ffffffcb;
  background: #ffffff56;
  border-radius: 23px;
  padding: 16px 18px;
  min-height: 124px;
  cursor: pointer;
  transition:
    transform var(--ui-motion-base) var(--ui-ease-out),
    background var(--ui-motion-base) var(--ui-ease-out),
    box-shadow var(--ui-motion-base) var(--ui-ease-out);
  color: var(--ui-ink);
}
.ai-suggestions button:is(:hover, :focus-visible) {
  box-shadow: 0 10px 26px #36536b12;
  transform: translateY(-4px);
  background: #ffffffa8;
}
.ai-suggestions button:active {
  transform: translateY(-1px) scale(0.985);
}
.suggestion-arrow {
  transition: transform var(--ui-motion-base) var(--ui-ease-out);
}
.ai-suggestions button:hover .suggestion-arrow {
  transform: translate(2px, -2px);
}
.suggestion-symbol {
  display: grid;
  place-items: center;
  background: #ffffffa6;
  border-radius: 50%;
  width: 38px;
  height: 38px;
  margin-bottom: 12px;
}
.ai-suggestions strong {
  font-size: 15px;
  font-weight: 600;
}
.ai-suggestions button > span:last-child {
  font-size: 12px;
  color: var(--ui-muted);
  margin-top: 8px;
  line-height: 1.6;
}
.suggestion-arrow {
  position: absolute;
  right: 18px;
  top: 25px;
  color: var(--ui-muted);
}
.conversation-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin: 14px 0 0;
  border-bottom: 1px solid #ffffffad;
  padding-bottom: 12px;
}
.conversation-heading h1 {
  font-size: 17px;
  max-width: 80%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 700;
  margin: 0;
}
.conversation-heading > span {
  font-size: 12px;
  color: var(--ui-muted);
}
.conversation-heading {
  flex-shrink: 0;
}
.history-tools {
  display: grid;
  gap: 12px;
  margin-bottom: 24px;
}
.history-list {
  position: relative;
}
.ai-history-move,
.ai-history-enter-active,
.ai-history-leave-active {
  transition:
    opacity var(--ui-motion-base) var(--ui-ease-out),
    transform var(--ui-motion-base) var(--ui-ease-out);
}
.ai-history-enter-from,
.ai-history-leave-to {
  opacity: 0;
  transform: translateY(6px);
}
.ai-history-leave-active {
  position: absolute;
  width: 100%;
  pointer-events: none;
}
.history-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px;
  border-radius: 14px;
  margin: 6px 0;
  transition: background var(--ui-motion-fast) var(--ui-ease-out);
}
.history-item:focus-within,
.history-item:hover,
.history-item.selected {
  background: #edf4fa;
}
.history-select {
  border: 0;
  background: none;
  display: grid;
  text-align: left;
  gap: 7px;
  cursor: pointer;
  min-width: 0;
  flex: 1;
  padding: 8px;
}
.history-select strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
  font-weight: 500;
}
.history-select span {
  font-size: 12px;
  color: var(--ui-muted);
}
@media (prefers-reduced-motion: reduce) {
  .ai-suggestions button:is(:hover, :active, :focus-visible),
  .ai-suggestions button:hover .suggestion-arrow,
  .ai-actions button:active {
    transform: none;
  }
}
@media (max-width: 900px) {
  .ai-workspace {
    padding: 18px;
  }
  .ai-suggestions {
    gap: 10px;
  }
  .ai-suggestions button {
    padding: 14px 12px;
  }
}
@media (max-width: 650px) {
  .ai-workspace {
    padding: 14px 12px 10px;
    border-radius: 22px;
  }
  .ai-actions button {
    font-size: 0;
    padding: 10px;
  }
  .ai-actions button :deep(svg) {
    width: 18px;
  }
  .ai-welcome {
    padding: 12px 0 18px;
  }
  .ai-welcome h1 {
    font-size: clamp(26px, 6vw, 34px);
    letter-spacing: -1px;
    margin-bottom: 14px;
  }
  .ai-overline {
    font-size: 12px !important;
    letter-spacing: 2px;
    margin-bottom: 12px !important;
  }
  .ai-welcome > p:last-child {
    font-size: 12px;
  }
  .ai-suggestions {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    margin-top: 12px;
    gap: 8px;
  }
  .ai-suggestions button {
    min-height: 0;
    padding: 13px 12px;
    border-radius: 15px;
  }
  .suggestion-symbol {
    display: none;
  }
  .suggestion-arrow {
    top: 14px;
    right: 12px;
    width: 14px;
  }
  .ai-suggestions strong {
    font-size: 13px;
  }
  .ai-suggestions button > span:last-child {
    display: none;
  }
  .conversation-heading > span {
    display: none;
  }
  .conversation-heading {
    margin-top: 12px;
    padding-bottom: 10px;
  }
  .conversation-heading h1 {
    font-size: 14px;
    max-width: 100%;
  }
}
@media (max-height: 760px) and (min-width: 651px) {
  .ai-workspace {
    padding-top: 14px;
    padding-bottom: 10px;
  }
  .ai-welcome {
    padding: 12px 0;
  }
  .ai-welcome h1 {
    font-size: 34px;
    margin-bottom: 10px;
  }
  .ai-overline {
    margin-bottom: 10px !important;
  }
  .ai-suggestions {
    margin-top: 12px;
    gap: 10px;
  }
  .ai-suggestions button {
    min-height: 0;
    padding: 13px 16px;
    border-radius: 16px;
  }
  .suggestion-symbol {
    display: none;
  }
  .suggestion-arrow {
    top: 14px;
    right: 12px;
  }
  .ai-suggestions button > span:last-child {
    margin-top: 5px;
  }
}
@media (max-height: 620px) {
  .ai-overline,
  .ai-welcome > p:last-child {
    display: none;
  }
  .ai-welcome h1 {
    font-size: 26px;
    margin: 0;
  }
  .ai-welcome {
    padding: 6px 0;
  }
  .ai-topbar {
    min-height: 32px;
  }
  .ai-brand-mark {
    width: 32px;
    height: 32px;
  }
  .ai-brand small {
    display: none;
  }
  .ai-suggestions button > span:last-child {
    display: none;
  }
}
@media (max-height: 460px) {
  .ai-reveal {
    display: none;
  }
  .ai-welcome h1 {
    font-size: 20px;
  }
}
</style>
