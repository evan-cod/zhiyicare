<script setup lang="ts">
/* global HTMLButtonElement, HTMLDetailsElement */
import { onMounted, ref, watch } from 'vue'
import type { ChatMessage } from '@/features/ai-workbench/composables/useAiChat'
import { renderCitedMarkdown } from '@/shared/utils/markdown'
import UiIcon from '@/ui/components/UiIcon.vue'
import { useProgressiveReplies, useTranscriptScroll } from './useTranscriptMotion'
const props = withDefaults(defineProps<{ messages: ChatMessage[]; stageLabel?: string; loading?: boolean }>(), {
  stageLabel: '',
  loading: false
})
const emit = defineEmits<{ retry: [question: string] }>()
const viewport = ref<HTMLElement>()
const content = ref<HTMLElement>()
const { textFor, isPresenting, reducedMotion } = useProgressiveReplies(() => props.messages)
const {
  showJump,
  scrollToBottom,
  scheduleFollow,
  detach,
  onScroll,
  onWheel,
  onKeydown,
  onTouchStart,
  onTouchMove,
  onPointerDown
} = useTranscriptScroll(viewport, content, () => props.messages, reducedMotion)
watch(() => props.messages.map((message) => textFor(message)), scheduleFollow, { flush: 'post' })
const announcement = ref('')
const observed = new Map<string, boolean>()
props.messages.forEach((message) => observed.set(message.messageId, Boolean(message.streaming)))
onMounted(() => {
  if (props.messages.some((message) => message.role === 'assistant' && message.streaming)) {
    announcement.value = '护理助手开始生成回答。'
  }
})
watch(
  () =>
    props.messages.map((message) => ({
      id: message.messageId,
      role: message.role,
      streaming: Boolean(message.streaming),
      status: message.status,
      content: message.content
    })),
  (rows) => {
    for (const message of rows) {
      if (message.role !== 'assistant') continue
      const previous = observed.get(message.id)
      if (message.streaming && previous !== true) announcement.value = '护理助手开始生成回答。'
      else if (previous === true && !message.streaming)
        announcement.value =
          message.status === '已停止生成'
            ? '护理助手已停止生成。'
            : message.status
              ? `护理助手回答未完成：${message.status}`
              : `护理助手回答完成：${message.content.slice(0, 180)}`
      observed.set(message.id, message.streaming)
    }
    if (!rows.length) {
      announcement.value = ''
      observed.clear()
    }
  }
)
function returnToLatest() {
  scrollToBottom(true)
  viewport.value?.focus({ preventScroll: true })
}
function sourceLabel(message: ChatMessage) {
  if (message.status) return '未完成回答'
  const labels: Record<string, string> = {
    DOCUMENT: '参考知识库文档',
    GENERAL: '通用护理知识',
    BUSINESS: '已授权业务数据',
    UNAVAILABLE: '暂不可用',
    REFUSAL: '服务范围说明',
    ASSISTANT: '护理助手'
  }
  return labels[message.answerSource ?? ''] ?? '历史回答'
}
function activateCitation(event: MouseEvent, messageId: string) {
  const trigger = (event.target as HTMLElement).closest<HTMLButtonElement>('button[data-source-index]')
  if (!trigger) return
  const details = document.getElementById(
    `chat-citation-${messageId}-${trigger.dataset.sourceIndex}`
  ) as HTMLDetailsElement | null
  if (details) {
    detach()
    details.open = true
    details.querySelector('summary')?.focus({ preventScroll: true })
    const reducedMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
    details.scrollIntoView?.({ behavior: reducedMotion ? 'auto' : 'smooth', block: 'nearest' })
  }
}
function retry(index: number) {
  const question = props.messages
    .slice(0, index)
    .reverse()
    .find((message) => message.role === 'user')?.content
  if (question) emit('retry', question)
}
defineExpose({ scrollToBottom })
</script>

<template>
  <div class="transcript-shell">
    <div
      ref="viewport"
      class="transcript"
      role="region"
      aria-label="对话内容"
      tabindex="0"
      @scroll.passive="onScroll"
      @wheel.passive="onWheel"
      @keydown="onKeydown"
      @touchstart.passive="onTouchStart"
      @touchmove.passive="onTouchMove"
      @pointerdown="onPointerDown"
    >
      <div ref="content" class="transcript-content">
        <p class="sr-only" role="status" aria-live="polite">{{ announcement }}</p>
        <div v-if="loading" class="history-loading">正在读取对话记录…</div>
        <article v-for="(message, index) in messages" :key="message.messageId" class="message" :class="message.role">
          <template v-if="message.role === 'user'"
            ><div class="user-message">{{ message.content }}</div></template
          >
          <template v-else>
            <div class="assistant-identity">
              <span class="assistant-mark"><UiIcon name="sparkles" :size="17" /></span><strong>智颐</strong
              ><span>{{
                message.streaming ? '正在回答' : isPresenting(message) ? '正在呈现' : sourceLabel(message)
              }}</span>
            </div>
            <!-- eslint-disable vue/no-v-html -- output sanitized by renderCitedMarkdown -->
            <div
              class="markdown"
              @click="activateCitation($event, message.messageId)"
              v-html="
                renderCitedMarkdown(
                  textFor(message),
                  message.streaming || isPresenting(message) ? [] : message.citations
                )
              "
            />
            <div v-if="message.streaming || isPresenting(message)" class="thinking">
              <span class="thinking-dots" aria-hidden="true"><i></i><i></i><i></i></span>
              <span>{{
                message.streaming ? stageLabel || (textFor(message) ? '继续生成中' : '正在整理信息') : '正在呈现回答'
              }}</span>
            </div>
            <p v-if="message.status" class="message-status">
              {{ message.status
              }}<button v-if="!message.streaming" type="button" @click="retry(index)">重新提问</button>
            </p>
            <p v-if="message.status === '已停止生成'" class="message-warning">本次部分内容仅保留在当前页面。</p>
            <p v-for="warning in message.warnings" :key="warning" class="message-warning">{{ warning }}</p>
            <p v-if="message.retrievalStatus === 'UNAVAILABLE'" class="message-warning">
              知识库检索暂不可用，请留意回答来源。
            </p>
            <div v-if="message.citations?.length && !message.streaming && !isPresenting(message)" class="citations">
              <span class="citations-caption"
                ><UiIcon name="book" :size="14" /> 参考来源 · {{ message.citations.length }}</span
              >
              <details
                v-for="(citation, citationIndex) in message.citations"
                :id="`chat-citation-${message.messageId}-${citation.sourceIndex ?? citationIndex + 1}`"
                :key="`${citation.chunkId}-${citationIndex}`"
              >
                <summary
                  @click="!($event.currentTarget as HTMLElement).parentElement?.hasAttribute('open') && detach()"
                >
                  <span class="source-number">{{ citation.sourceIndex ?? citationIndex + 1 }}</span>{{
                    citation.documentTitle
                  }}<small>v{{ citation.documentVersion }} · {{ citation.section }}</small>
                </summary>
                <p>{{ citation.snippet }}</p>
              </details>
            </div>
          </template>
        </article>
      </div>
    </div>
    <Transition name="jump-latest">
      <button v-if="showJump" class="jump-to-latest" type="button" aria-label="回到最新回答" @click="returnToLatest">
        <UiIcon name="chevron-down" :size="17" /><span>回到最新</span>
      </button>
    </Transition>
  </div>
</template>

<style scoped>
.transcript-shell {
  position: relative;
  display: flex;
  flex: 1 1 0;
  min-height: 0;
  min-width: 0;
}
.transcript-content {
  display: flow-root;
  min-height: 100%;
}
.jump-to-latest {
  position: absolute;
  bottom: 14px;
  left: 50%;
  transform: translateX(-50%);
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 9px 14px;
  border: 1px solid #ffffff;
  border-radius: 22px;
  background: #ffffffed;
  color: var(--ui-ink);
  box-shadow: 0 5px 22px #53668021;
  backdrop-filter: blur(12px);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
  white-space: nowrap;
}
.jump-to-latest:hover {
  background: white;
}
.jump-latest-enter-active,
.jump-latest-leave-active {
  transition:
    opacity 180ms ease,
    translate 180ms ease;
}
.jump-latest-enter-from,
.jump-latest-leave-to {
  opacity: 0;
  translate: 0 5px;
}
.transcript {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
  overflow-anchor: none;
  overscroll-behavior-y: contain;
  scrollbar-gutter: stable;
  padding: 10px 14px 30px 4px;
  scrollbar-width: thin;
  scrollbar-color: #d4d9e3 transparent;
}
.history-loading {
  text-align: center;
  padding: 40px;
  color: var(--ui-muted);
}
.message {
  margin: 20px 0 32px;
  line-height: 1.85;
  font-size: 14px;
  animation: message-arrive var(--ui-motion-base) var(--ui-ease-out) both;
}
@keyframes message-arrive {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}
.message.user {
  display: flex;
  justify-content: flex-end;
}
.user-message {
  background: #ffffffa8;
  border: 1px solid #ffffffb8;
  border-radius: 22px 22px 5px 22px;
  padding: 14px 20px;
  max-width: 80%;
  white-space: pre-wrap;
}
.assistant-identity {
  display: flex;
  align-items: center;
  gap: 9px;
  margin-bottom: 14px;
}
.assistant-identity strong {
  font-size: 14px;
}
.assistant-identity > span:last-child {
  font-size: 12px;
  color: var(--ui-muted);
}
.assistant-mark {
  display: grid;
  place-items: center;
  background: white;
  width: 30px;
  height: 30px;
  border-radius: 50%;
}
.markdown {
  padding-left: 39px;
  color: var(--ui-ink);
  overflow-wrap: anywhere;
}
.markdown :deep(p) {
  margin: 0 0 14px;
}
.markdown :deep(h1),
.markdown :deep(h2),
.markdown :deep(h3) {
  font-size: 17px;
  margin: 18px 0 10px;
}
.markdown :deep(li) {
  margin: 5px 0;
}
.markdown :deep(pre) {
  overflow: auto;
  padding: 16px;
  border-radius: 15px;
  background: #ffffff8c;
}
.markdown :deep(table) {
  width: 100%;
  border-collapse: collapse;
}
.markdown :deep(th),
.markdown :deep(td) {
  text-align: left;
  border-bottom: 1px solid #d9dee5;
  padding: 9px;
}
.markdown :deep(.source-marker button) {
  border: 0;
  padding: 0 4px;
  color: var(--ui-blue);
  background: #e8eefb;
  border-radius: 4px;
  cursor: pointer;
}
.thinking {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--ui-muted);
  font-size: 12px;
  margin-left: 39px;
}
.thinking i {
  display: block;
  width: 5px;
  height: 5px;
  background: #808ca6;
  border-radius: 50%;
  animation: breathe 1.4s infinite;
}
.thinking-dots {
  display: flex;
  align-items: center;
  gap: 4px;
  height: 24px;
}
.thinking i:nth-child(2) {
  animation-delay: 160ms;
}
.thinking i:nth-child(3) {
  animation-delay: 320ms;
}
.message-status,
.message-warning {
  margin-left: 39px;
  font-size: 12px;
  color: #7d5b17;
}
.message-status button {
  margin-left: 12px;
  background: none;
  border: 0;
  text-decoration: underline;
  color: var(--ui-blue);
  cursor: pointer;
}
.citations {
  margin: 15px 0 0 39px;
  display: grid;
  gap: 6px;
}
.citations-caption {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
  color: var(--ui-muted);
}
.citations details {
  border: 1px solid #ffffffc9;
  border-radius: 12px;
  background: #ffffff5c;
  padding: 9px 13px;
}
.citations details:is(:hover, :focus-within, [open]) {
  background: #ffffffa8;
  border-color: var(--ui-glass);
}
.citations summary::after {
  content: '';
  display: inline-block;
  width: 6px;
  height: 6px;
  border-right: 1.5px solid currentColor;
  border-bottom: 1.5px solid currentColor;
  margin: 0 4px 2px 11px;
  transform: rotate(45deg);
  transition: transform var(--ui-motion-base) var(--ui-ease-out);
}
.citations details[open] summary::after {
  transform: rotate(225deg);
}
.citations summary {
  font-size: 12px;
  cursor: pointer;
  list-style: none;
}
.citations small {
  color: var(--ui-muted);
  margin-left: 10px;
  font-size: 12px;
}
.source-number {
  display: inline-grid;
  place-items: center;
  min-width: 19px;
  height: 19px;
  background: #e7e9f4;
  border-radius: 5px;
  font-size: 12px;
  margin-right: 8px;
}
.citations p {
  font-size: 12px;
  color: var(--ui-muted);
  padding: 5px 0 0;
  white-space: pre-wrap;
}
.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
}
@keyframes breathe {
  50% {
    opacity: 0.35;
  }
}
@media (prefers-reduced-motion: reduce) {
  .thinking i {
    animation: none;
  }
}
@media (max-width: 700px) {
  .markdown {
    padding-left: 0;
  }
  .citations,
  .thinking,
  .message-warning,
  .message-status {
    margin-left: 0;
  }
  .citations small {
    display: block;
    margin-left: 28px;
  }
  .user-message {
    max-width: 93%;
  }
}
</style>
