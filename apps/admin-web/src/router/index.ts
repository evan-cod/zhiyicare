import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/ui/pages/auth/LoginPage.vue'),
      meta: { public: true }
    },
    {
      path: '/',
      component: () => import('@/ui/layouts/MainLayout.vue'),
      children: [
        { path: '', redirect: '/dashboard' },
        {
          path: 'dashboard',
          name: 'dashboard',
          component: () => import('@/ui/pages/dashboard/DashboardPage.vue'),
          meta: { title: '首页概览', permission: 'dashboard:read' }
        },
        {
          path: 'residents',
          name: 'residents',
          component: () => import('@/ui/pages/residents/ResidentListPage.vue'),
          meta: { title: '老人档案', permission: 'resident:read' }
        },
        {
          path: 'residents/:id',
          name: 'resident-detail',
          component: () => import('@/ui/pages/residents/ResidentDetailPage.vue'),
          meta: { title: '老人详情', permission: 'resident:read' }
        },
        {
          path: 'beds',
          name: 'beds',
          component: () => import('@/ui/pages/beds/BedLayoutPage.vue'),
          meta: { title: '床位管理', permission: 'facility:manage', anyOf: ['facility:read', 'facility:manage'] }
        },
        {
          path: 'care-plans',
          name: 'care-plans',
          component: () => import('@/ui/pages/care-plans/CarePlansView.vue'),
          meta: { title: '护理计划', permission: 'care-plan:read' }
        },
        {
          path: 'my-tasks',
          name: 'my-tasks',
          props: (route) => ({ overdue: route.query.overdue === 'true' }),
          component: () => import('@/ui/pages/care-tasks/MyTasksPage.vue'),
          meta: { title: '我的任务', permission: 'care-task:read' }
        },
        {
          path: 'care-tasks',
          name: 'care-tasks',
          props: (route) => ({ overdue: route.query.overdue === 'true' }),
          component: () => import('@/ui/pages/care-tasks/CareTaskPage.vue'),
          meta: { title: '护理任务', permission: 'care-task:read' }
        },
        {
          path: 'reports',
          name: 'reports',
          props: (route) => ({ pending: route.query.review === 'PENDING' }),
          component: () => import('@/ui/pages/reports/ReportListPage.vue'),
          meta: { title: '体检报告', permission: 'report:read' }
        },
        {
          path: 'reports/:id',
          name: 'report-detail',
          component: () => import('@/ui/pages/reports/ReportDetailPage.vue'),
          props: (route) => ({ reportId: Number(route.params.id) }),
          meta: { title: '报告详情', permission: 'report:read' }
        },
        {
          path: 'ai',
          name: 'ai-workbench',
          component: () => import('@/ui/pages/ai/AiWorkspacePage.vue'),
          meta: { title: '护理助手', permission: 'ai:chat' }
        },
        {
          path: 'knowledge',
          name: 'knowledge',
          component: () => import('@/ui/pages/knowledge/KnowledgeView.vue'),
          meta: { title: '知识库', anyOf: ['knowledge:read', 'knowledge:manage'] }
        },
        {
          path: 'audit',
          name: 'audit',
          component: () => import('@/ui/pages/audit/AuditPage.vue'),
          meta: { title: '操作记录', permission: 'audit:read' }
        },
        {
          path: 'system',
          name: 'system',
          component: () => import('@/ui/pages/system/SystemPage.vue'),
          meta: { title: '系统概览', permission: 'system:manage' }
        }
      ]
    },
    { path: '/:pathMatch(.*)*', redirect: '/' }
  ]
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (to.meta.public) return true
  if (!auth.me) await auth.fetchMe()
  if (!auth.me) return { name: 'login', query: { redirect: to.fullPath } }
  const canAccess = (meta: typeof to.meta) => {
    const anyOf = meta.anyOf as string[] | undefined
    if (anyOf) return anyOf.some((p) => auth.can(p))
    const permission = meta.permission as string | undefined
    return !permission || auth.can(permission)
  }
  if (canAccess(to.meta)) return true
  // 只有可访问的首页才作为回退目标，避免错误权限配置导致自我重定向。
  const home = router.resolve(auth.homePath)
  if (to.path === home.path || !canAccess(home.meta)) return false
  return { path: home.path }
})

export default router
