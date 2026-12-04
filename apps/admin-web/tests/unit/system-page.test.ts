import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick, type App } from 'vue'
import { createPinia } from 'pinia'
import { useAuthStore, type Me } from '@/stores/auth'
import SystemPage from '@/ui/pages/system/SystemPage.vue'

const mounted: Array<{ app: App; root: HTMLElement }> = []

function makeMe(overrides: Partial<Me> = {}): Me {
  return {
    id: 3,
    username: 'admin',
    displayName: '系统管理员',
    roles: ['ADMIN'],
    permissions: ['system:manage', 'facility:manage'],
    ...overrides
  }
}

function mountPage(me = makeMe()) {
  const pinia = createPinia()
  const auth = useAuthStore(pinia)
  auth.me = me
  const root = document.createElement('div')
  document.body.append(root)
  const app = createApp(SystemPage)
  app.use(pinia)
  app.mount(root)
  const record = { app, root }
  mounted.push(record)
  return {
    root,
    unmount() {
      const index = mounted.indexOf(record)
      if (index >= 0) mounted.splice(index, 1)
      app.unmount()
      root.remove()
    }
  }
}

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date(2026, 11, 4, 8, 9, 10))
})

afterEach(() => {
  while (mounted.length) {
    const { app, root } = mounted.pop()!
    app.unmount()
    root.remove()
  }
  vi.useRealTimers()
})

describe('新系统概览页', () => {
  it('只展示现有账号数据与五项静态功能登记', () => {
    const { root } = mountPage()

    expect(root.querySelector('.account-identity')?.textContent).toContain('系统管理员')
    expect(root.querySelector('.account-identity')?.textContent).toContain('@admin · 系统管理员')
    expect(root.querySelector('.account-roles')?.textContent).toContain('ADMIN')
    expect(root.querySelector('.permission-heading')?.textContent).toContain('2 项')
    expect(root.querySelectorAll('.permission')).toHaveLength(2)
    expect(root.querySelector('.permission-list')?.getAttribute('tabindex')).toBe('0')

    const rows = Array.from(root.querySelectorAll('tbody tr'))
    expect(rows).toHaveLength(5)
    expect(rows.map((row) => row.querySelector('.module-name')?.textContent?.trim())).toEqual([
      '账号与权限',
      '床位结构',
      '护理业务',
      '知识库',
      '护理助手与报告'
    ])
    expect(root.textContent).toContain('平台已实现能力的静态登记，不代表实时服务运行状态')
    expect(root.textContent).toContain('所有访问仍由服务端逐接口校验')
  })

  it('使用设备本地时钟每秒更新，并在卸载时清理定时器', async () => {
    const { root, unmount } = mountPage()
    const time = root.querySelector<HTMLTimeElement>('.clock-time')!

    expect(time.textContent).toBe('08:09:10')
    expect(root.querySelector('.clock-main')?.textContent).toContain('2026年12月4日 周五')
    expect(root.querySelector('.clock-head')?.textContent).toContain('系统管理员视角')
    expect(vi.getTimerCount()).toBe(1)

    await vi.advanceTimersByTimeAsync(1000)
    await nextTick()
    expect(time.textContent).toBe('08:09:11')

    unmount()
    expect(vi.getTimerCount()).toBe(0)
  })

  it('没有权限记录时保留原空态与零项计数', () => {
    const { root } = mountPage(makeMe({ roles: [], permissions: [] }))

    expect(root.querySelector('.permission-heading')?.textContent).toContain('0 项')
    expect(root.querySelector('.permission-empty')?.textContent).toBe('当前账号暂无权限记录')
    expect(root.querySelector('.clock-head')?.textContent).toContain('用户视角')
  })
})
