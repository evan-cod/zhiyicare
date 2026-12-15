import { ref, watch, type Ref } from 'vue'
import { prefersReducedMotion, scrollFraction } from './interaction'

export function useWorkspaceScroll(viewport: Ref<HTMLElement | undefined>, stage: Ref<HTMLElement | undefined>) {
  const progressBar = ref<HTMLElement>()
  const scrolled = ref(false)
  const showReturn = ref(false)
  watch(
    [viewport, stage],
    ([main, content], _, onCleanup) => {
      if (!main || !content) return
      const update = () => {
        const top = Math.max(0, main.scrollTop)
        scrolled.value = top > 1
        showReturn.value = top > 160
        if (progressBar.value) progressBar.value.style.transform = `scaleX(${scrollFraction(main)})`
      }
      const observer = typeof ResizeObserver === 'undefined' ? undefined : new ResizeObserver(update)
      observer?.observe(main)
      observer?.observe(content)
      main.addEventListener('scroll', update, { passive: true })
      update()
      onCleanup(() => {
        observer?.disconnect()
        main.removeEventListener('scroll', update)
      })
    },
    { flush: 'post' }
  )
  function backToTop() {
    viewport.value?.focus({ preventScroll: true })
    viewport.value?.scrollTo({ top: 0, behavior: prefersReducedMotion() ? 'auto' : 'smooth' })
  }
  return { progressBar, scrolled, showReturn, backToTop }
}
