import { ref } from 'vue'
type ToastKind = 'success' | 'error' | 'info' | 'warning'
const messages = ref<{ id: number; kind: ToastKind; message: string }[]>([])
let nextId = 0
const timers = new Map<number, ReturnType<typeof setTimeout>>()
function dismiss(id: number) {
  clearTimeout(timers.get(id))
  timers.delete(id)
  messages.value = messages.value.filter((message) => message.id !== id)
}
function push(kind: ToastKind, message: string) {
  const id = ++nextId
  messages.value.push({ id, kind, message })
  timers.set(
    id,
    setTimeout(() => dismiss(id), kind === 'error' ? 9000 : 4200)
  )
}
export const toast = {
  success: (message: string) => push('success', message),
  error: (message: string) => push('error', message),
  info: (message: string) => push('info', message),
  warning: (message: string) => push('warning', message)
}
export const useUiToasts = () => ({ messages, dismiss })
