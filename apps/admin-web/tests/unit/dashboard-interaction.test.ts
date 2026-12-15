/* eslint-disable vue/one-component-per-file -- isolated Vue harnesses for both chart components */
import { afterEach, describe, expect, it, vi } from 'vitest'
import { createApp, h, nextTick, ref, type App } from 'vue'
import TaskTrend from '@/ui/pages/dashboard/TaskTrend.vue'
import OverviewDistribution from '@/ui/pages/dashboard/OverviewDistribution.vue'
import { clickFeedback } from '@/ui/composables/interaction'
import type { Overview } from '@/features/dashboard/api/dashboard'

const points = [
  { date: '2026-12-13', total: 0, completed: 0 },
  { date: '2026-12-14', total: 12, completed: 3 },
  { date: '2026-12-15', total: 4, completed: 4 }
]
const buildings = [
  { buildingId: 1, buildingName: '合成楼 A', total: 5, occupied: 4 },
  { buildingId: 2, buildingName: '合成楼 B', total: 5, occupied: 0 }
]
const overview: Overview = {
  scope: 'ALL',
  dataAsOf: '2026-12-15T09:00:00+08:00',
  totalResidents: 4,
  activeResidents: 4,
  totalBeds: 10,
  occupiedBeds: 4,
  freeBeds: 6,
  todayTotalTasks: 4,
  todayPendingTasks: 1,
  todayInProgressTasks: 1,
  todayCompletedTasks: 2,
  todayCancelledTasks: 0,
  caregiversCount: 2
}
let app: App | undefined
const root = document.createElement('div')
function mountDistribution(supervisor: boolean) {
  const filter = ref('')
  app = createApp({
    render: () =>
      h(OverviewDistribution, {
        overview,
        buildings,
        supervisor,
        filter: filter.value,
        'onUpdate:filter': (value: string) => {
          filter.value = value
        }
      })
  })
  app.component('RouterLink', {
    render() {
      return h('a', this.$slots.default?.())
    }
  })
  app.mount(root)
  return filter
}
function mountChart() {
  document.body.append(root)
  app = createApp(TaskTrend, { points, loading: false })
  app.mount(root)
  return root.querySelectorAll<globalThis.HTMLButtonElement>('.bar-column')
}
afterEach(() => {
  app?.unmount()
  app = undefined
  root.remove()
  vi.unstubAllGlobals()
})

describe('工作台图表交互', () => {
  it('同一批数据切换口径和图形，零值始终没有柱高', async () => {
    const bars = mountChart()
    expect(bars[0].querySelector<HTMLElement>('.bar-total')?.style.height).toBe('0%')
    expect(root.querySelector('.chart-summary strong')?.textContent).toBe('16')
    root.querySelector<HTMLElement>('[aria-label="任务口径"] button:last-child')!.click()
    await nextTick()
    expect(root.querySelector('.chart-summary strong')?.textContent).toBe('7')
    expect(bars[1].querySelector<HTMLElement>('.bar-fill')?.style.height).toBe('25%')
    root.querySelector<HTMLElement>('[aria-label="折线图"]')!.click()
    await nextTick()
    expect(root.querySelectorAll('.line-dot')).toHaveLength(3)
    expect(root.querySelector('.line-plot path[stroke-dasharray]')).not.toBeNull()
    expect(bars[1].querySelector('.bar-label')?.textContent).toBe('3')
  })
  it('可固定日详情，方向键移动，Escape 取消，分母为零时不编造完成率', async () => {
    const bars = mountChart()
    bars[0].focus()
    bars[0].click()
    bars[1].dispatchEvent(new Event('pointerenter'))
    await nextTick()
    expect(bars[0].getAttribute('aria-pressed')).toBe('true')
    expect(root.querySelector('.chart-tooltip b')?.textContent).toBe('—')
    bars[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }))
    await nextTick()
    expect(document.activeElement).toBe(bars[1])
    expect(root.querySelector('.chart-tooltip b')?.textContent).toBe('25%')
    bars[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await nextTick()
    expect(root.querySelector('.highlighted')).toBeNull()
    expect(root.querySelector('.bar-column[aria-pressed="true"]')).toBeNull()
  })
  it('主管楼栋预览离开后恢复，点击固定及复位不会改变任务筛选', async () => {
    const filter = mountDistribution(true)
    const [first, second] = root.querySelectorAll<globalThis.HTMLButtonElement>('.building-list button')
    const ring = () => root.querySelector('.ring-label strong')?.textContent
    expect(ring()).toBe('40%')
    first.dispatchEvent(new Event('pointerenter'))
    await nextTick()
    expect(ring()).toBe('80%')
    first.dispatchEvent(new Event('pointerleave'))
    await nextTick()
    expect(ring()).toBe('40%')
    second.click()
    await nextTick()
    expect(ring()).toBe('0%')
    expect(root.querySelector('.ring-value')?.getAttribute('stroke-linecap')).toBe('butt')
    root.querySelector<HTMLElement>('.reset-selection')!.click()
    await nextTick()
    expect(ring()).toBe('40%')
    expect(filter.value).toBe('')
  })
  it('护理员仅显示本人四种状态，悬停只预览，点击才联动筛选', async () => {
    const filter = mountDistribution(false)
    expect(root.textContent).not.toContain('合成楼')
    expect(root.textContent).not.toContain('入住')
    const rows = root.querySelectorAll<globalThis.HTMLButtonElement>('.building-list button')
    expect(rows).toHaveLength(4)
    rows[0].dispatchEvent(new Event('pointerenter'))
    await nextTick()
    expect(root.querySelector('.ring-label')?.textContent).toContain('25%')
    expect(filter.value).toBe('')
    rows[0].click()
    await nextTick()
    expect(filter.value).toBe('PENDING')
    rows[0].click()
    await nextTick()
    expect(filter.value).toBe('')
  })
})

it('连续点击只保留最新反馈，减少动态效果、禁用和离场按钮跳过动画', () => {
  const button = document.createElement('button')
  const cancel = vi.fn()
  const animate = vi.fn(() => ({ cancel }))
  Object.defineProperty(button, 'animate', { value: animate })
  button.addEventListener('click', clickFeedback)
  const fire = () => button.dispatchEvent(new MouseEvent('click'))
  vi.stubGlobal('matchMedia', () => ({ matches: false }))
  fire()
  fire()
  expect(cancel).toHaveBeenCalledOnce()
  button.disabled = true
  fire()
  button.disabled = false
  button.dataset.phase = 'closing'
  fire()
  delete button.dataset.phase
  vi.stubGlobal('matchMedia', () => ({ matches: true }))
  fire()
  expect(animate).toHaveBeenCalledTimes(2)
})
