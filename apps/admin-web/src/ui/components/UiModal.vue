<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import UiIcon from './UiIcon.vue'
import { scrollFraction } from '../composables/interaction'
const props = withDefaults(
  defineProps<{ modelValue?: boolean; open?: boolean; title: string; width?: string; busy?: boolean }>(),
  { width: '640px', modelValue: undefined, open: undefined }
)
const emit = defineEmits<{ 'update:modelValue': [boolean]; close: []; 'after-close': [] }>()
const shown = computed(() => props.modelValue ?? props.open ?? false)
const dialog = ref<globalThis.HTMLDialogElement>()
const content = ref<HTMLElement>()
const progress = ref<HTMLElement>()
function updateProgress() {
  const viewport = content.value
  if (!viewport || !progress.value) return
  progress.value.style.transform = `scaleX(${scrollFraction(viewport)})`
}
const phase = ref<'closed' | 'open' | 'closing'>('closed')
let returnFocus: HTMLElement | null = null
let closeTimer: ReturnType<typeof setTimeout> | undefined
let generation = 0
let disposed = false
let shellRevision = 0
function contentVersion() {
  // Parent close handlers can immediately clear their detail/form state. Keep the last
  // visible shell during departure, and release it once the native dialog is hidden.
  if (shown.value || phase.value === 'closed') shellRevision++
  return shellRevision
}

function clearCloseTimer() {
  if (closeTimer !== undefined) clearTimeout(closeTimer)
  closeTimer = undefined
}
function restoreFocus() {
  const target = returnFocus
  returnFocus = null
  if (target?.isConnected) target.focus({ preventScroll: true })
}
function closeNativeDialog() {
  const element = dialog.value
  if (!element?.open) return
  const active = document.activeElement
  const shouldRestore = !active || active === document.body || element.contains(active)
  element.close()
  if (shouldRestore) restoreFocus()
  else returnFocus = null
}
function finishClose() {
  if (shown.value || disposed || phase.value !== 'closing') return
  clearCloseTimer()
  closeNativeDialog()
  phase.value = 'closed'
  emit('after-close')
}
function transitionFinished(event: globalThis.TransitionEvent) {
  if (event.target === dialog.value && !event.pseudoElement && event.propertyName === 'transform') finishClose()
}
function transitionTime(element: HTMLElement) {
  const style = getComputedStyle(element)
  if (style.transitionProperty === 'none') return 0
  const milliseconds = (value: string) => parseFloat(value) * (value.trim().endsWith('ms') ? 1 : 1000) || 0
  const durations = style.transitionDuration.split(',').map(milliseconds)
  const delays = style.transitionDelay.split(',').map(milliseconds)
  return Math.max(0, ...durations.map((duration, index) => duration + (delays[index % delays.length] ?? 0)))
}
function blockLeavingInteraction(event: Event) {
  if (phase.value !== 'closing') return
  event.preventDefault()
  event.stopPropagation()
}
function close() {
  if (props.busy || !shown.value) return
  emit('update:modelValue', false)
  emit('close')
}
function focusTrap(event: KeyboardEvent) {
  if (phase.value === 'closing') {
    event.preventDefault()
    return
  }
  if (event.key !== 'Tab') return
  const focusable = Array.from(
    dialog.value?.querySelectorAll<HTMLElement>(
      'button:not(:disabled),a[href],input:not(:disabled),select:not(:disabled),textarea:not(:disabled),[tabindex="0"]'
    ) ?? []
  )
  if (!focusable.length) {
    event.preventDefault()
    return
  }
  const first = focusable[0],
    last = focusable[focusable.length - 1]
  if (event.shiftKey && document.activeElement === first) {
    event.preventDefault()
    last?.focus()
  }
  if (!event.shiftKey && document.activeElement === last) {
    event.preventDefault()
    first?.focus()
  }
}
watch(
  shown,
  async (value) => {
    const current = ++generation
    clearCloseTimer()
    await nextTick()
    if (disposed || current !== generation) return
    const element = dialog.value
    if (!element) return
    if (value) {
      // Reopening during departure reverses the same transition and preserves the original opener.
      if (!element.open) {
        returnFocus = document.activeElement as HTMLElement
        element.showModal()
        if (content.value) content.value.scrollTop = 0
        updateProgress()
        // Establish the hidden starting style before changing the transition target.
        element.getBoundingClientRect()
      }
      phase.value = 'open'
    } else if (element.open) {
      phase.value = 'closing'
      await nextTick()
      if (disposed || current !== generation) return
      const duration = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ? 0 : transitionTime(element)
      if (!duration) finishClose()
      // Keep the native modal/backdrop active until departure completes; the timer covers
      // interrupted transitions and browsers that omit transitionend in background tabs.
      else closeTimer = setTimeout(finishClose, duration + 50)
    }
  },
  { immediate: true }
)
onBeforeUnmount(() => {
  disposed = true
  generation++
  clearCloseTimer()
  closeNativeDialog()
})
</script>
<template>
  <dialog
    ref="dialog"
    class="ui-modal"
    :data-phase="phase"
    :style="{ maxWidth: width }"
    aria-modal="true"
    :aria-label="title"
    @cancel.prevent="close"
    @transitionend="transitionFinished"
    @click.capture="phase === 'closing' ? blockLeavingInteraction : undefined"
    @submit.capture="phase === 'closing' ? blockLeavingInteraction : undefined"
    @keydown.capture="phase === 'closing' ? blockLeavingInteraction : undefined"
    @click="
      (event) => {
        if (event.target === dialog) close()
      }
    "
    @keydown="focusTrap"
  >
    <div v-memo="[contentVersion()]" class="modal-shell">
      <header class="modal-head">
        <h2>{{ title }}</h2>
        <span ref="progress" class="dialog-progress" aria-hidden="true"></span>
        <button class="btn icon-btn" aria-label="关闭" :disabled="busy || phase === 'closing'" @click="close">
          <UiIcon name="close" />
        </button>
      </header>
      <div ref="content" class="modal-content" @scroll.passive="updateProgress"><slot /></div>
      <footer v-if="$slots.footer" class="modal-foot"><slot name="footer" /></footer>
    </div>
  </dialog>
</template>

<style scoped>
.modal-head {
  position: relative;
}
.dialog-progress {
  position: absolute;
  inset: auto 0 -1px;
  height: 2px;
  background: var(--ui-glass);
  pointer-events: none;
  transform: scaleX(0);
  transform-origin: left;
}
.ui-modal {
  --ui-overlay-duration: var(--ui-motion-base, 240ms);
  opacity: 0;
  transform: translate3d(0, 18px, 0) scale(0.975);
  transition:
    opacity var(--ui-overlay-duration) var(--ui-ease-out, cubic-bezier(0.22, 1, 0.36, 1)),
    transform var(--ui-overlay-duration) var(--ui-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}
.ui-modal[data-phase='open'] {
  opacity: 1;
  transform: translate3d(0, 0, 0) scale(1);
}
.ui-modal[data-phase='closing'] {
  --ui-overlay-duration: var(--ui-motion-fast, 160ms);
  transform: translate3d(0, 10px, 0) scale(0.985);
}
.ui-modal::backdrop {
  opacity: 0;
  transition: opacity var(--ui-motion-base, 240ms) var(--ui-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}
.ui-modal[data-phase='open']::backdrop {
  opacity: 1;
}
.ui-modal[data-phase='closing']::backdrop {
  transition-duration: var(--ui-motion-fast, 160ms);
}
.ui-modal.ui-drawer {
  --ui-overlay-duration: var(--ui-motion-slow, 360ms);
  transform: translate3d(calc(100% + 24px), 0, 0);
}
.ui-modal.ui-drawer[data-phase='open'] {
  transform: translate3d(0, 0, 0);
}
.ui-modal.ui-drawer[data-phase='closing'] {
  --ui-overlay-duration: var(--ui-motion-base, 240ms);
}
.ui-modal.ui-drawer::backdrop {
  transition-duration: var(--ui-motion-slow, 360ms);
}
.ui-modal.ui-drawer[data-phase='closing']::backdrop {
  transition-duration: var(--ui-motion-base, 240ms);
}
@media (prefers-reduced-motion: reduce) {
  .ui-modal,
  .ui-modal::backdrop {
    transition: none;
  }
  .ui-modal,
  .ui-modal.ui-drawer {
    transform: none;
  }
}
</style>
