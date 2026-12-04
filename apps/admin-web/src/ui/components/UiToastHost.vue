<script setup lang="ts">
import { useUiToasts } from '../composables/toast'
import UiIcon from './UiIcon.vue'
const { messages, dismiss } = useUiToasts()
function leave(element: globalThis.Element) {
  const toast = element as HTMLElement
  toast.style.width = `${toast.getBoundingClientRect().width}px`
  toast.style.top = `${toast.offsetTop}px`
  toast.setAttribute('inert', '')
}
</script>
<template>
  <TransitionGroup name="toast" tag="div" class="toast-host" aria-live="polite" @before-leave="leave">
    <div
      v-for="item in messages"
      :key="item.id"
      class="toast"
      :class="`is-${item.kind}`"
      :role="item.kind === 'error' ? 'alert' : 'status'"
    >
      <UiIcon :name="item.kind === 'error' ? 'warning' : 'check-circle'" /><span>{{ item.message }}</span
      ><button class="btn icon-btn" aria-label="关闭提示" @click="dismiss(item.id)">
        <UiIcon name="close" :size="16" />
      </button>
    </div>
  </TransitionGroup>
</template>
