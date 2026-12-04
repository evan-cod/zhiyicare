<script setup lang="ts">
/* global HTMLTextAreaElement */
import { nextTick, onMounted, onScopeDispose, ref, watch } from 'vue'
import UiIcon from '@/ui/components/UiIcon.vue'
const props = withDefaults(
  defineProps<{ modelValue: string; sending?: boolean; disabled?: boolean; welcome?: boolean; model?: string }>(),
  { sending: false, disabled: false, welcome: false, model: '' }
)
const input = ref<HTMLTextAreaElement>()
const inputHeight = ref(props.welcome ? 48 : 28)
let resizeObserver: ResizeObserver | undefined
function fitInput() {
  const element = input.value
  if (!element) return
  const previous = element.style.height
  const transition = element.style.transition
  // Measure intrinsic text height without measuring an in-flight height transition.
  element.style.transition = 'none'
  element.style.height = '0px'
  const contentHeight = element.scrollHeight
  element.style.height = previous
  void element.offsetHeight
  element.style.transition = transition
  inputHeight.value = Math.min(144, Math.max(props.welcome ? 48 : 28, contentHeight))
}
watch(
  () => [props.modelValue, props.welcome],
  () => {
    void nextTick(fitInput)
  },
  { flush: 'post' }
)
onMounted(() => {
  fitInput()
  if (typeof ResizeObserver === 'undefined' || !input.value) return
  let previousWidth = 0
  resizeObserver = new ResizeObserver(([entry]) => {
    if (!entry || entry.contentRect.width === previousWidth) return
    previousWidth = entry.contentRect.width
    fitInput()
  })
  resizeObserver.observe(input.value)
})
onScopeDispose(() => resizeObserver?.disconnect())
defineExpose({ focusInput: () => input.value?.focus({ preventScroll: true }) })
const emit = defineEmits<{ 'update:modelValue': [value: string]; send: []; stop: []; suggestion: [] }>()
function submit() {
  if (!props.sending && !props.disabled && props.modelValue.trim()) emit('send')
}
function keydown(event: KeyboardEvent) {
  if (event.key !== 'Enter' || event.shiftKey || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  submit()
}
</script>

<template>
  <form class="ai-composer" :class="{ welcome }" @submit.prevent="submit">
    <div class="composer-box">
      <textarea
        ref="input"
        :value="modelValue"
        aria-label="输入护理问题"
        :placeholder="welcome ? '有什么我可以帮你？试试询问护理规范、老人档案或今日任务…' : '继续提问…'"
        :disabled="disabled"
        rows="1"
        :style="{ height: `${inputHeight}px` }"
        @input="emit('update:modelValue', ($event.target as HTMLTextAreaElement).value)"
        @keydown="keydown"
      />
      <div class="composer-tools">
        <span class="context-chip"><UiIcon name="book" :size="15" /> 护理知识 · 业务查询</span>
        <span class="compact-model">{{ model || '智颐护理助手' }}</span>
        <span class="keyboard-hint">Enter 发送 · Shift + Enter 换行</span>
        <button
          :type="sending ? 'button' : 'submit'"
          class="send-button"
          :class="sending ? 'stop' : 'send'"
          :disabled="!sending && (disabled || !modelValue.trim())"
          :aria-label="sending ? '停止生成' : '发送问题'"
          @click="sending && emit('stop')"
        >
          <span class="send-icon" :class="{ visible: !sending }" aria-hidden="true">
            <UiIcon name="arrow-up" :size="23" />
          </span>
          <span class="send-icon stop-icon" :class="{ visible: sending }" aria-hidden="true">
            <span class="stop-square"></span>
          </span>
        </button>
      </div>
    </div>
  </form>
</template>

<style scoped>
.ai-composer {
  padding: 6px;
  background: rgba(255, 255, 255, 0.43);
  border: 1px solid rgba(255, 255, 255, 0.85);
  border-radius: 24px;
  box-shadow: 0 12px 35px #64779408;
  backdrop-filter: blur(16px);
  transition:
    border-radius var(--ui-ai-dock-duration, 520ms) var(--ui-ease-out),
    padding var(--ui-ai-dock-duration, 520ms) var(--ui-ease-out),
    border-color var(--ui-motion-base) var(--ui-ease-out),
    box-shadow var(--ui-motion-base) var(--ui-ease-out);
}
.ai-composer:focus-within {
  border-color: #8d9cb9;
  box-shadow: 0 0 0 3px #6e86b314;
}
.composer-box {
  background: #ffffffa3;
  border-radius: 18px;
  padding: 12px 16px 10px;
  transition: padding var(--ui-ai-dock-duration, 520ms) var(--ui-ease-out);
}
textarea {
  display: block;
  width: 100%;
  resize: none;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  border: 0;
  background: transparent;
  outline: none;
  box-shadow: none;
  padding: 0;
  min-height: 0;
  max-height: min(144px, 25dvh);
  font: inherit;
  font-size: 15px;
  line-height: 28px;
  color: var(--ui-ink);
  transition: height var(--ui-ai-dock-duration, 520ms) var(--ui-ease-out);
}
textarea::placeholder {
  color: var(--ui-muted);
}
.composer-tools {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-top: 8px;
}
.context-chip {
  display: flex;
  align-items: center;
  gap: 7px;
  background: transparent;
  border-radius: 24px;
  color: var(--ui-ink);
  padding: 4px 0;
  white-space: nowrap;
  transition:
    padding var(--ui-ai-dock-duration, 520ms) var(--ui-ease-out),
    background 240ms,
    color 240ms;
  font-size: 12px;
}
.keyboard-hint {
  display: none;
  margin-left: auto;
  font-size: 12px;
  color: var(--ui-muted);
}
.send-button {
  display: grid;
  place-items: center;
  margin-left: auto;
  border: 0;
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background: #090a0b;
  color: #fff;
  cursor: pointer;
  flex-shrink: 0;
  transition:
    background var(--ui-motion-fast) var(--ui-ease-out),
    opacity var(--ui-motion-fast) var(--ui-ease-out),
    transform var(--ui-motion-fast) var(--ui-ease-out);
}
.send-icon {
  grid-area: 1 / 1;
  display: grid;
  place-items: center;
  opacity: 0;
  transform: translateY(5px) scale(0.7);
  transition:
    opacity var(--ui-motion-fast) var(--ui-ease-out),
    transform var(--ui-motion-base) var(--ui-ease-out);
}
.stop-icon {
  transform: scale(0.6) rotate(-45deg);
}
.send-icon.visible {
  opacity: 1;
  transform: none;
}
.send-button:active:not(:disabled) {
  transform: scale(0.93);
}
.send-button:disabled {
  opacity: 0.3;
  cursor: not-allowed;
}
.send-button:hover:not(:disabled) {
  background: #30333c;
}
.stop-square {
  width: 13px;
  height: 13px;
  background: white;
  border-radius: 3px;
}
.compact-model {
  margin-left: auto;
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.compact-model + .keyboard-hint + .send-button {
  margin-left: 0;
}
.welcome {
  padding: 8px;
  border-radius: 28px;
}
.welcome .composer-box {
  padding: 18px 18px 14px;
}
.welcome .context-chip {
  background: #17181c;
  color: #fff;
  padding: 8px 12px;
}
.welcome .compact-model {
  display: block;
}
.welcome .keyboard-hint {
  display: none;
}
.ai-composer.welcome .send-button {
  margin-left: 0;
}
.ai-composer:not(.welcome) {
  padding: 4px;
  border-radius: 26px;
}
.ai-composer:not(.welcome) .composer-box {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 36px;
  align-items: end;
  gap: 14px;
  padding: 6px 10px 6px 16px;
  border-radius: 22px;
}
.ai-composer:not(.welcome) textarea {
  align-self: center;
}
.ai-composer:not(.welcome) .composer-tools {
  margin: 0;
  width: 36px;
  height: 36px;
}
.ai-composer:not(.welcome) .context-chip,
.ai-composer:not(.welcome) .compact-model,
.ai-composer:not(.welcome) .keyboard-hint {
  display: none;
}
@media (max-width: 700px) {
  .keyboard-hint,
  .welcome .keyboard-hint {
    display: none;
  }
  .context-chip {
    font-size: 12px;
    padding: 4px 0;
  }
  .composer-box {
    padding: 10px 12px;
  }
  .welcome .composer-box {
    padding: 14px 12px 10px;
  }
  .context-chip :deep(svg) {
    display: none;
  }
  .composer-tools {
    gap: 8px;
  }
  .compact-model {
    max-width: 96px;
  }
  .model-label {
    max-width: 120px;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .ai-composer {
    border-radius: 24px;
  }
}
@media (max-height: 620px) {
  .welcome textarea {
    max-height: 56px;
  }
  .welcome .composer-box {
    padding: 12px;
  }
}
</style>
