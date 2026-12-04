import { describe, expect, it } from 'vitest'
import { getActiveNavPath, getNavItems, getRoleLabel, getScopeLabel, groupNavItems } from '../../src/router/navigation'
import type { NavItem, NavigationAccess, NavigationRoles } from '../../src/router/navigation'

type Role = 'SUPERVISOR' | 'CAREGIVER' | 'ADMIN'

function roles(role?: Role): NavigationRoles {
  return {
    isSupervisor: role === 'SUPERVISOR',
    isCaregiver: role === 'CAREGIVER',
    isAdmin: role === 'ADMIN'
  }
}

function access(role: Role, permissions: string[]): NavigationAccess {
  return {
    ...roles(role),
    can: (permission) => permissions.includes(permission)
  }
}

const supervisor = access('SUPERVISOR', [
  'resident:read',
  'facility:read',
  'facility:manage',
  'care-plan:read',
  'care-task:read',
  'dashboard:read',
  'knowledge:read',
  'knowledge:manage',
  'report:read',
  'ai:chat'
])

const caregiver = access('CAREGIVER', [
  'resident:read',
  'facility:read',
  'care-plan:read',
  'care-task:read',
  'dashboard:read',
  'knowledge:read',
  'report:read',
  'ai:chat'
])

const admin = access('ADMIN', ['system:manage', 'facility:manage', 'knowledge:manage'])

describe('角色导航', () => {
  it('护理主管显示全机构业务导航，床位读取权优先且知识库使用管理权', () => {
    expect(getNavItems(supervisor)).toEqual([
      { path: '/dashboard', label: '首页概览', icon: 'home', group: '照护', permission: 'dashboard:read' },
      { path: '/residents', label: '老人档案', icon: 'user', group: '照护', permission: 'resident:read' },
      { path: '/beds', label: '床位管理', icon: 'building', group: '照护', permission: 'facility:read' },
      {
        path: '/care-plans',
        label: '护理计划',
        icon: 'clipboard',
        group: '照护',
        permission: 'care-plan:read'
      },
      {
        path: '/care-tasks',
        label: '护理任务',
        icon: 'check-circle',
        group: '照护',
        permission: 'care-task:read'
      },
      { path: '/reports', label: '体检报告', icon: 'file', group: '智能', permission: 'report:read' },
      { path: '/ai', label: '护理助手', icon: 'chat', group: '智能', permission: 'ai:chat' },
      { path: '/knowledge', label: '知识库', icon: 'book', group: '智能', permission: 'knowledge:manage' }
    ])
  })

  it('护理员只显示我的任务，不显示主管的计划和全机构任务', () => {
    expect(getNavItems(caregiver)).toEqual([
      { path: '/dashboard', label: '首页概览', icon: 'home', group: '照护', permission: 'dashboard:read' },
      { path: '/residents', label: '老人档案', icon: 'user', group: '照护', permission: 'resident:read' },
      { path: '/beds', label: '床位管理', icon: 'building', group: '照护', permission: 'facility:read' },
      {
        path: '/my-tasks',
        label: '我的任务',
        icon: 'check-circle',
        group: '照护',
        permission: 'care-task:read'
      },
      { path: '/reports', label: '体检报告', icon: 'file', group: '智能', permission: 'report:read' },
      { path: '/ai', label: '护理助手', icon: 'chat', group: '智能', permission: 'ai:chat' },
      { path: '/knowledge', label: '知识库', icon: 'book', group: '智能', permission: 'knowledge:read' }
    ])
  })

  it('管理员只显示系统、纯床位结构和知识库管理，不显示老人业务数据入口', () => {
    expect(getNavItems(admin)).toEqual([
      { path: '/system', label: '系统概览', icon: 'server', group: '管理', permission: 'system:manage' },
      { path: '/beds', label: '床位结构', icon: 'bed', group: '照护', permission: 'facility:manage' },
      { path: '/knowledge', label: '知识库', icon: 'book', group: '智能', permission: 'knowledge:manage' }
    ])
  })

  it('角色专属入口最终仍受权限过滤', () => {
    expect(getNavItems(access('SUPERVISOR', ['care-task:read'])).map((item) => item.path)).toEqual(['/care-tasks'])
    expect(getNavItems(access('CAREGIVER', []))).toEqual([])
  })
})

describe('导航分组与激活路径', () => {
  it('按首次出现顺序分组并保持组内菜单顺序', () => {
    const summarize = (items: NavItem[]) =>
      groupNavItems(items).map(([group, entries]) => [group, entries.map((item) => item.path)])

    expect(summarize(getNavItems(supervisor))).toEqual([
      ['照护', ['/dashboard', '/residents', '/beds', '/care-plans', '/care-tasks']],
      ['智能', ['/reports', '/ai', '/knowledge']]
    ])
    expect(summarize(getNavItems(admin))).toEqual([
      ['管理', ['/system']],
      ['照护', ['/beds']],
      ['智能', ['/knowledge']]
    ])
  })

  it('详情路径激活所属菜单，路径段之外不误匹配', () => {
    const items = getNavItems(supervisor)

    expect(getActiveNavPath(items, '/residents/42')).toBe('/residents')
    expect(getActiveNavPath(items, '/reports/report-1')).toBe('/reports')
    expect(getActiveNavPath(items, '/care-tasks')).toBe('/care-tasks')
    expect(getActiveNavPath(items, '/residents-archive')).toBe('')
    expect(getActiveNavPath(items, '/')).toBe('')
  })

  it('嵌套菜单同时匹配时选择最长路径', () => {
    const item = (path: string): NavItem => ({ path, label: path, icon: 'icon', group: 'group', permission: 'read' })
    const items = [item('/care'), item('/care/tasks')]

    expect(getActiveNavPath(items, '/care/tasks/123')).toBe('/care/tasks')
  })
})

describe('角色与数据范围文案', () => {
  it.each([
    ['SUPERVISOR', '护理主管', '全机构视角'],
    ['CAREGIVER', '护理员', '本人负责范围'],
    ['ADMIN', '系统管理员', '系统管理视角']
  ] as const)('%s 使用约定文案', (role, roleLabel, scopeLabel) => {
    expect(getRoleLabel(roles(role))).toBe(roleLabel)
    expect(getScopeLabel(roles(role))).toBe(scopeLabel)
  })

  it('保留多角色优先级和未知角色回退', () => {
    expect(getRoleLabel({ isSupervisor: true, isCaregiver: true, isAdmin: true })).toBe('护理主管')
    expect(getScopeLabel({ isSupervisor: true, isCaregiver: true, isAdmin: true })).toBe('系统管理视角')
    expect(getRoleLabel(roles())).toBe('用户')
    expect(getScopeLabel(roles())).toBe('本人负责范围')
  })
})
