export interface NavItem {
  path: string
  label: string
  icon: string
  group: string
  permission: string
}

export interface NavigationRoles {
  isSupervisor: boolean
  isCaregiver: boolean
  isAdmin: boolean
}

export interface NavigationAccess extends NavigationRoles {
  can(permission: string): boolean
}

export type NavGroup = [group: string, items: NavItem[]]

export function getNavItems(access: NavigationAccess): NavItem[] {
  const items: NavItem[] = [
    { path: '/system', label: '系统概览', icon: 'server', group: '管理', permission: 'system:manage' },
    { path: '/dashboard', label: '首页概览', icon: 'home', group: '照护', permission: 'dashboard:read' },
    { path: '/residents', label: '老人档案', icon: 'user', group: '照护', permission: 'resident:read' }
  ]

  // 有业务查看权的人看布局（含入住信息）；管理员只有配置权，看纯结构。
  if (access.can('facility:read')) {
    items.push({ path: '/beds', label: '床位管理', icon: 'building', group: '照护', permission: 'facility:read' })
  } else if (access.can('facility:manage')) {
    items.push({ path: '/beds', label: '床位结构', icon: 'bed', group: '照护', permission: 'facility:manage' })
  }

  if (access.isSupervisor) {
    items.push({
      path: '/care-plans',
      label: '护理计划',
      icon: 'clipboard',
      group: '照护',
      permission: 'care-plan:read'
    })
    items.push({
      path: '/care-tasks',
      label: '护理任务',
      icon: 'check-circle',
      group: '照护',
      permission: 'care-task:read'
    })
  }

  if (access.isCaregiver) {
    items.push({
      path: '/my-tasks',
      label: '我的任务',
      icon: 'check-circle',
      group: '照护',
      permission: 'care-task:read'
    })
  }

  if (access.can('report:read')) {
    items.push({ path: '/reports', label: '体检报告', icon: 'file', group: '智能', permission: 'report:read' })
  }
  if (access.can('ai:chat')) {
    items.push({ path: '/ai', label: '护理助手', icon: 'chat', group: '智能', permission: 'ai:chat' })
  }
  if (access.can('knowledge:read') || access.can('knowledge:manage')) {
    const permission = access.can('knowledge:manage') ? 'knowledge:manage' : 'knowledge:read'
    items.push({ path: '/knowledge', label: '知识库', icon: 'book', group: '智能', permission })
  }

  return items.filter((item) => access.can(item.permission))
}

export function groupNavItems(items: readonly NavItem[]): NavGroup[] {
  const map = new Map<string, NavItem[]>()
  items.forEach((item) => {
    const list = map.get(item.group) ?? []
    list.push(item)
    map.set(item.group, list)
  })
  return [...map.entries()]
}

export function getActiveNavPath(items: readonly NavItem[], currentPath: string): string {
  const match = items
    .filter((item) => currentPath === item.path || currentPath.startsWith(item.path + '/'))
    .sort((a, b) => b.path.length - a.path.length)[0]
  return match?.path ?? ''
}

export function getRoleLabel(access: NavigationRoles): string {
  if (access.isSupervisor) return '护理主管'
  if (access.isCaregiver) return '护理员'
  if (access.isAdmin) return '系统管理员'
  return '用户'
}

export function getScopeLabel(access: NavigationRoles): string {
  if (access.isAdmin) return '系统管理视角'
  if (access.isSupervisor) return '全机构视角'
  return '本人负责范围'
}
