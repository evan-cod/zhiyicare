/* eslint-disable vue/one-component-per-file -- local link and dialog stubs isolate page wiring */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, defineComponent, h, nextTick, type App } from 'vue'
import { createPinia } from 'pinia'
import { useAuthStore, type Me } from '@/stores/auth'
import type { Resident } from '@/shared/api/residents'
import type { CarePlan } from '@/features/care-plans/api/carePlans'
import CarePlansView from '@/ui/pages/care-plans/CarePlansView.vue'

const mocks = vi.hoisted(() => ({
  items: vi.fn(),
  byResident: vi.fn(),
  create: vi.fn(),
  publish: vi.fn(),
  residents: vi.fn(),
  batch: vi.fn(),
  error: vi.fn(),
  success: vi.fn(),
  warning: vi.fn()
}))

vi.mock('@/features/care-plans/api/carePlans', () => ({
  carePlansApi: {
    items: mocks.items,
    byResident: mocks.byResident,
    create: mocks.create,
    publish: mocks.publish
  }
}))
vi.mock('@/shared/api/residents', () => ({ residentsApi: { list: mocks.residents } }))
vi.mock('@/shared/api/careTasks', () => ({ careTasksApi: { batch: mocks.batch } }))
vi.mock('@/ui/composables/toast', () => ({
  toast: { error: mocks.error, success: mocks.success, warning: mocks.warning }
}))
vi.mock('@/ui/components/UiModal.vue', async () => {
  const { defineComponent, h } = await import('vue')
  return {
    default: defineComponent({
      props: { modelValue: Boolean, title: { type: String, required: true } },
      emits: ['update:modelValue'],
      setup(props, { slots, emit }) {
        return () =>
          props.modelValue
            ? h('section', { role: 'dialog', 'aria-label': props.title }, [
                h('button', { 'aria-label': '关闭', onClick: () => emit('update:modelValue', false) }, '关闭'),
                slots.default?.(),
                slots.footer?.()
              ])
            : null
      }
    })
  }
})

const residents: Resident[] = [
  { id: 1, name: '王梅', residentNo: 'R-001', gender: 'FEMALE', status: 'ACTIVE', caregivers: [] },
  { id: 2, name: '李兰', residentNo: 'R-002', gender: 'FEMALE', status: 'ACTIVE', caregivers: [] }
]

function plan(id: number, residentId: number, status: CarePlan['status'], note: string): CarePlan {
  return {
    id,
    residentId,
    versionNo: id,
    status,
    startDate: '2026-12-04',
    note,
    items: [{ careItemId: 10, careItemName: '晨间护理', frequency: '每日一次', timeSlots: '08:00' }]
  }
}

const plans = [plan(11, 1, 'ACTIVE', '王梅已发布方案'), plan(12, 1, 'DRAFT', '王梅草稿')]
const secondPlans = [plan(21, 2, 'ACTIVE', '李兰已发布方案')]
const mounted: Array<{ app: App; root: HTMLElement }> = []

function mountPage(permissions = ['care-plan:manage', 'care-task:create']) {
  const pinia = createPinia()
  const auth = useAuthStore(pinia)
  auth.me = {
    id: 1,
    username: 'care-plan-page-test',
    displayName: '测试用户',
    roles: ['SUPERVISOR'],
    permissions
  } satisfies Me
  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(CarePlansView)
  app.use(pinia)
  app.component(
    'RouterLink',
    defineComponent({
      props: { to: { type: String, required: true } },
      setup(props, { slots }) {
        return () => h('a', { href: props.to }, slots.default?.())
      }
    })
  )
  app.mount(root)
  mounted.push({ app, root })
  return { root, auth }
}

async function flush() {
  for (let index = 0; index < 12; index++) {
    await Promise.resolve()
    await nextTick()
  }
}

function button(root: ParentNode, text: string) {
  const found = [...root.querySelectorAll<HTMLButtonElement>('button')].find((item) => item.textContent?.includes(text))
  expect(found, `应显示按钮：${text}`).toBeDefined()
  return found!
}

function chooser(root: HTMLElement) {
  const dialog = root.querySelector<HTMLElement>('[role="dialog"][aria-label="选择照护对象"]')
  expect(dialog, '应打开老人选择弹窗').not.toBeNull()
  return dialog!
}

async function search(dialog: HTMLElement, value: string) {
  const input = dialog.querySelector<HTMLInputElement>('[aria-label="搜索老人"]')!
  input.value = value
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await flush()
}

beforeEach(() => {
  vi.resetAllMocks()
  mocks.items.mockResolvedValue([{ id: 10, code: 'C-010', name: '晨间护理', status: 'ENABLED' }])
  mocks.residents.mockResolvedValue({ items: residents, total: 2, page: 1, size: 100 })
  mocks.byResident.mockImplementation(async (id: number) => (id === 1 ? plans : secondPlans))
})

afterEach(() => {
  while (mounted.length) {
    const { app, root } = mounted.pop()!
    app.unmount()
    root.remove()
  }
})

describe('护理计划页面的紧凑对象选择', () => {
  it('按姓名和档案号搜索，取消选择保留原老人及其计划', async () => {
    const { root } = mountPage()
    await flush()
    expect(root.querySelector('[aria-label="选择李兰"]')).toBeNull()
    button(root, '切换老人').click()
    await flush()
    const dialog = chooser(root)

    await search(dialog, '李兰')
    expect(dialog.querySelector('[aria-label="选择李兰"]')).not.toBeNull()
    expect(dialog.querySelector('[aria-label="选择王梅"]')).toBeNull()
    await search(dialog, 'r-001')
    expect(dialog.querySelector('[aria-label="选择王梅"]')).not.toBeNull()
    expect(dialog.querySelector('[aria-label="选择李兰"]')).toBeNull()
    await search(dialog, '没有这位老人')
    expect(dialog.textContent).toContain('暂无匹配的老人')

    dialog.querySelector<HTMLButtonElement>('[aria-label="关闭"]')!.click()
    await flush()
    expect(root.querySelector('[role="dialog"]')).toBeNull()
    expect(root.querySelectorAll('.plan-card')).toHaveLength(2)
    expect(root.textContent).toContain('王梅已发布方案')
    expect(root.textContent).not.toContain('李兰已发布方案')
  })

  it('切换老人关闭选择弹窗并清除上一个老人的状态筛选', async () => {
    const { root } = mountPage()
    await flush()
    const filters = root.querySelector('[aria-label="计划状态"]')!
    button(filters, '草稿').click()
    await flush()
    expect(root.querySelectorAll('.plan-card')).toHaveLength(1)
    expect(root.querySelector('.plan-card')?.textContent).toContain('王梅草稿')
    expect(button(filters, '草稿').getAttribute('aria-pressed')).toBe('true')

    button(root, '切换老人').click()
    await flush()
    chooser(root).querySelector<HTMLButtonElement>('[aria-label="选择李兰"]')!.click()
    await flush()

    expect(root.querySelector('[role="dialog"]')).toBeNull()
    expect(button(filters, '全部计划').getAttribute('aria-pressed')).toBe('true')
    expect(button(filters, '草稿').getAttribute('aria-pressed')).toBe('false')
    expect(root.querySelectorAll('.plan-card')).toHaveLength(1)
    expect(root.querySelector('.plan-card')?.textContent).toContain('李兰已发布方案')
    expect(root.textContent).not.toContain('王梅草稿')
  })

  it('新布局分别遵循管理计划和生成任务权限，并只对适用版本显示操作', async () => {
    const { root, auth } = mountPage([])
    await flush()
    expect(root.textContent).not.toContain('新建护理计划')
    expect(root.textContent).not.toContain('发布计划')
    expect(root.textContent).not.toContain('生成护理任务')

    auth.me!.permissions = ['care-plan:manage']
    await flush()
    expect(button(root, '新建护理计划')).toBeDefined()
    const cards = [...root.querySelectorAll<HTMLElement>('.plan-card')]
    const active = cards.find((card) => card.textContent?.includes('王梅已发布方案'))!
    const draft = cards.find((card) => card.textContent?.includes('王梅草稿'))!
    expect(active.textContent).not.toContain('发布计划')
    expect(button(draft, '发布计划')).toBeDefined()
    expect(root.textContent).not.toContain('生成护理任务')

    auth.me!.permissions = ['care-task:create']
    await flush()
    expect(root.textContent).not.toContain('发布计划')
    expect(root.textContent).not.toContain('新建护理计划')
    button(active, '生成护理任务').click()
    await flush()
    expect(root.querySelector('[role="dialog"][aria-label="生成护理任务"]')).not.toBeNull()
    expect(draft.textContent).not.toContain('生成护理任务')
    expect(mocks.batch).not.toHaveBeenCalled()
  })

  it('计划读取失败显示可重试错误，不把加载失败显示成没有计划', async () => {
    const { root } = mountPage()
    await flush()
    mocks.byResident.mockRejectedValueOnce(new Error('护理计划暂时不可用'))
    root.querySelector<HTMLButtonElement>('[aria-label="刷新护理计划"]')!.click()
    await flush()

    expect(root.querySelector('[role="alert"]')?.textContent).toContain('护理计划暂时不可用')
    expect(root.querySelectorAll('.plan-card')).toHaveLength(0)
    expect(root.textContent).not.toMatch(/暂无.*护理计划|还没有护理计划/)
    button(root.querySelector('[role="alert"]')!, '重试').click()
    await flush()
    expect(root.querySelector('[role="alert"]')).toBeNull()
    expect(root.querySelectorAll('.plan-card')).toHaveLength(2)
  })
})
