import type { ObjectDirective } from 'vue'

export function scrollFraction(viewport: HTMLElement) {
  const range = viewport.scrollHeight - viewport.clientHeight
  return range > 0 ? Math.min(1, Math.max(0, viewport.scrollTop / range)) : 0
}

export function prefersReducedMotion() {
  return window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
}

// The selected control can wrap onto another row, or resize as its labels load.
// Offset coordinates are local to the group, independent of scrolling and page entry transforms.
const observers = new WeakMap<HTMLElement, ResizeObserver>()
function placeSelection(group: HTMLElement) {
  const active = group.querySelector<HTMLElement>('.active')
  if (!active?.offsetWidth) {
    delete group.dataset.sliding
    return
  }
  const { offsetLeft, offsetTop, offsetWidth, offsetHeight } = active
  group.style.setProperty('--ui-selection-x', `${offsetLeft}px`)
  group.style.setProperty('--ui-selection-y', `${offsetTop}px`)
  group.style.setProperty('--ui-selection-w', `${offsetWidth}px`)
  group.style.setProperty('--ui-selection-h', `${offsetHeight}px`)
  group.dataset.sliding = ''
}
export const vSlidingSelection: ObjectDirective<HTMLElement> = {
  mounted(group) {
    if (typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(() => placeSelection(group))
    observers.set(group, observer)
    observer.observe(group)
    placeSelection(group)
  },
  updated(group) {
    if (observers.has(group)) placeSelection(group)
  },
  unmounted(group) {
    observers.get(group)?.disconnect()
    observers.delete(group)
  }
}

// A quick click (including keyboard activation) can finish before :active is painted.
// Animate the individual scale/rotate properties so existing transforms stay intact.
const feedback = new WeakMap<HTMLElement, Animation>()
export function clickFeedback(event: MouseEvent) {
  if (!(event.target instanceof window.Element) || prefersReducedMotion()) return
  const control = event.target.closest<HTMLElement>('button, a[href], summary')
  if (
    !control ||
    control.closest(':disabled, [inert], [aria-disabled="true"], [data-phase="closing"]') ||
    control.matches('.mobile-backdrop, .brand, .bar-column')
  )
    return
  const refresh = control.querySelector<SVGElement>('[data-icon="refresh"]')
  const target = refresh ?? control
  if (!target.animate) return
  feedback.get(control)?.cancel()
  const animation = target.animate(
    refresh ? { rotate: ['0deg', '360deg'] } : { scale: [control.offsetWidth > 180 ? '0.987' : '0.96', '1'] },
    { duration: refresh ? 520 : 220, easing: 'cubic-bezier(0.22, 1, 0.36, 1)' }
  )
  feedback.set(control, animation)
}

// Flip long lists back to their controls only on an explicit page turn.
export function revealListStart(event: MouseEvent) {
  if (!(event.target instanceof window.Element) || !event.target.closest('button:enabled')) return
  const panel = event.target.closest<HTMLElement>('.panel')
  const main = panel?.closest('main')
  if (!panel || !main || panel.getBoundingClientRect().top >= main.getBoundingClientRect().top) return
  panel.scrollIntoView?.({ block: 'start', behavior: prefersReducedMotion() ? 'auto' : 'smooth' })
}
