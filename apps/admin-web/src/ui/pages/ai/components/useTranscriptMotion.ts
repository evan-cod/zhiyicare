import { computed, nextTick, onMounted, onScopeDispose, reactive, ref, watch, type Ref } from 'vue'
import type { ChatMessage } from '@/features/ai-workbench/composables/useAiChat'

type MessageSource = () => ChatMessage[]

/** Presentation buffers never alter the canonical, persisted answer. */
export function useProgressiveReplies(messages: MessageSource) {
  const displayed = reactive(new Map<string, string>())
  const animated = new Set<string>()
  const reducedMotion = ref(window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false)
  let timer: ReturnType<typeof setTimeout> | undefined
  let previousTick = 0
  let disposed = false

  function schedule() {
    if (timer !== undefined || disposed) return
    previousTick = performance.now()
    timer = setTimeout(tick, 32)
  }

  function tick() {
    timer = undefined
    const now = performance.now()
    const elapsed = Math.min(80, Math.max(16, now - previousTick))
    let pending = false
    for (const message of messages()) {
      if (!animated.has(message.messageId)) continue
      const text = displayed.get(message.messageId) ?? ''
      if (text === message.content) continue
      const remaining = Array.from(message.content.slice(text.length))
      // A little at a time for short replies; catch up gracefully when a provider batches tokens.
      const count = Math.max(1, Math.ceil((Math.max(90, remaining.length * 1.8) * elapsed) / 1000))
      displayed.set(message.messageId, text + remaining.slice(0, count).join(''))
      pending ||= count < remaining.length
    }
    if (pending) schedule()
  }

  watch(
    () =>
      messages().map(({ messageId, role, content, streaming, status }) => ({
        messageId,
        role,
        content,
        streaming,
        status
      })),
    (rows) => {
      const ids = new Set(rows.map((row) => row.messageId))
      for (const id of displayed.keys()) if (!ids.has(id)) displayed.delete(id)
      for (const id of animated) if (!ids.has(id)) animated.delete(id)
      let pending = false
      for (const message of rows) {
        const id = message.messageId
        if (message.role !== 'assistant') continue
        if (message.streaming) animated.add(id)
        if (!animated.has(id) || reducedMotion.value || message.status) {
          displayed.set(id, message.content)
          if (message.status) animated.delete(id)
          continue
        }
        const shown = displayed.get(id) ?? ''
        // A recovered answer can replace the stream. Keep only its matching visible prefix.
        if (!message.content.startsWith(shown)) {
          let prefix = 0
          while (prefix < shown.length && shown[prefix] === message.content[prefix]) prefix += 1
          displayed.set(id, message.content.slice(0, prefix))
        } else if (!displayed.has(id)) displayed.set(id, '')
        pending ||= displayed.get(id) !== message.content
      }
      if (pending) schedule()
      else if (timer !== undefined) {
        clearTimeout(timer)
        timer = undefined
      }
    },
    // A single batched delta and done can arrive before the next render. Register streaming immediately.
    { immediate: true, flush: 'sync' }
  )

  function motionChanged(event: MediaQueryListEvent) {
    reducedMotion.value = event.matches
    if (!event.matches) return
    if (timer !== undefined) clearTimeout(timer)
    timer = undefined
    for (const message of messages()) displayed.set(message.messageId, message.content)
  }
  const media = window.matchMedia?.('(prefers-reduced-motion: reduce)')
  media?.addEventListener?.('change', motionChanged)
  onScopeDispose(() => {
    disposed = true
    if (timer !== undefined) clearTimeout(timer)
    media?.removeEventListener?.('change', motionChanged)
  })

  const textFor = (message: ChatMessage) => displayed.get(message.messageId) ?? message.content
  const isPresenting = (message: ChatMessage) => message.role === 'assistant' && textFor(message) !== message.content
  return { textFor, isPresenting, reducedMotion }
}

/** Follow the answer until the reader deliberately leaves it; resizing never re-enables following. */
export function useTranscriptScroll(
  viewport: Ref<HTMLElement | undefined>,
  content: Ref<HTMLElement | undefined>,
  messages: MessageSource,
  reducedMotion: Ref<boolean>
) {
  const following = ref(true)
  const distanceFromBottom = ref(0)
  const showJump = computed(() => !following.value && distanceFromBottom.value > 24)
  let frame: number | undefined
  let snapNextFrame = true
  let lastTop = 0
  let intent: 'up' | 'down' | null = null
  let pointerDown = false
  let touchY: number | undefined
  let observer: ResizeObserver | undefined
  let disposed = false

  function measure() {
    const el = viewport.value
    distanceFromBottom.value = el ? Math.max(0, el.scrollHeight - el.clientHeight - el.scrollTop) : 0
  }
  function scheduleFollow() {
    measure()
    if (disposed || !following.value || frame !== undefined) return
    frame = requestAnimationFrame(() => {
      frame = undefined
      const el = viewport.value
      if (!el || !following.value) return
      const bottom = Math.max(0, el.scrollHeight - el.clientHeight)
      const difference = bottom - el.scrollTop
      const keepMoving = !snapNextFrame && !reducedMotion.value && Math.abs(difference) > 1
      // Ease line growth over a few frames; every input handler can cancel this immediately.
      el.scrollTop = keepMoving ? el.scrollTop + difference * 0.4 : bottom
      snapNextFrame = false
      lastTop = el.scrollTop
      measure()
      if (keepMoving) scheduleFollow()
    })
  }
  function detach() {
    following.value = false
    snapNextFrame = false
    if (frame !== undefined) cancelAnimationFrame(frame)
    frame = undefined
    measure()
  }
  function scrollToBottom(smooth = false) {
    following.value = true
    intent = null
    snapNextFrame = !smooth || reducedMotion.value
    scheduleFollow()
  }
  function onScroll() {
    const el = viewport.value
    if (!el) return
    measure()
    const movingUp = el.scrollTop < lastTop - 1
    // Viewport growth can clamp scrollTop downward without any user action. Only actual
    // input (wheel/touch/keyboard above, or a held scrollbar here) suspends following.
    if (intent === 'up' || (pointerDown && movingUp && distanceFromBottom.value > 2)) detach()
    else if ((intent === 'down' || (pointerDown && el.scrollTop > lastTop)) && distanceFromBottom.value <= 32) {
      following.value = true
      scheduleFollow()
    }
    lastTop = el.scrollTop
    intent = null
  }
  function onWheel(event: WheelEvent) {
    if (!event.deltaY || Math.abs(event.deltaX) > Math.abs(event.deltaY)) return
    intent = event.deltaY < 0 ? 'up' : 'down'
    if (intent === 'up') detach()
  }
  function onKeydown(event: KeyboardEvent) {
    if (event.target instanceof HTMLElement && event.target.closest('input, textarea, select, button, summary, a'))
      return
    if (['ArrowUp', 'PageUp', 'Home'].includes(event.key) || (event.key === ' ' && event.shiftKey)) {
      intent = 'up'
      detach()
    } else if (['ArrowDown', 'PageDown', 'End', ' '].includes(event.key)) intent = 'down'
  }
  function onTouchStart(event: TouchEvent) {
    touchY = event.touches[0]?.clientY
  }
  function onTouchMove(event: TouchEvent) {
    const nextY = event.touches[0]?.clientY
    if (nextY === undefined || touchY === undefined) return
    if (nextY !== touchY) {
      intent = nextY > touchY ? 'up' : 'down'
      if (intent === 'up') detach()
    }
    touchY = nextY
  }
  function onPointerDown() {
    // Selecting text or grabbing the scrollbar takes precedence over a queued follow frame.
    pointerDown = true
    detach()
  }
  function onPointerUp() {
    pointerDown = false
  }
  watch(
    () => messages()[0]?.messageId,
    () => {
      following.value = true
      intent = null
      lastTop = 0
      snapNextFrame = true
      void nextTick(scheduleFollow)
    }
  )
  onMounted(() => {
    if (typeof ResizeObserver !== 'undefined') {
      observer = new ResizeObserver(scheduleFollow)
      if (viewport.value) observer.observe(viewport.value)
      if (content.value) observer.observe(content.value)
    }
    window.addEventListener('pointerup', onPointerUp)
    window.addEventListener('pointercancel', onPointerUp)
    scheduleFollow()
  })
  onScopeDispose(() => {
    disposed = true
    if (frame !== undefined) cancelAnimationFrame(frame)
    observer?.disconnect()
    window.removeEventListener('pointerup', onPointerUp)
    window.removeEventListener('pointercancel', onPointerUp)
  })
  return {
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
  }
}
