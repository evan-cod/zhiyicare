<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import ZyIcon from '@/shared/components/ZyIcon.vue'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

interface NavItem { path: string; label: string; icon: string; group: string; permission: string }

const navItems = computed<NavItem[]>(() => {
  const items: NavItem[] = [
    { path: '/system', label: '系统概览', icon: 'server', group: '管理', permission: 'system:manage' },
    { path: '/dashboard', label: '首页概览', icon: 'grid', group: '照护', permission: 'dashboard:read' },
    { path: '/residents', label: '老人档案', icon: 'users', group: '照护', permission: 'resident:read' },
  ]
  // 有业务查看权的人看布局（含入住信息）；管理员只有配置权，看纯结构
  if (auth.can('facility:read')) {
    items.push({ path: '/beds', label: '床位管理', icon: 'bed', group: '照护', permission: 'facility:read' })
  } else if (auth.can('facility:manage')) {
    items.push({ path: '/beds', label: '床位结构', icon: 'bed', group: '照护', permission: 'facility:manage' })
  }
  if (auth.isSupervisor) {
    items.push({ path: '/care-plans', label: '护理计划', icon: 'clipboard', group: '照护', permission: 'care-plan:read' })
    items.push({ path: '/care-tasks', label: '护理任务', icon: 'check-circle', group: '照护', permission: 'care-task:read' })
  }
  if (auth.isCaregiver) {
    items.push({ path: '/my-tasks', label: '我的任务', icon: 'check-circle', group: '照护', permission: 'care-task:read' })
  }
  if (auth.can('report:read')) {
    items.push({ path: '/reports', label: '体检报告', icon: 'file', group: '智能', permission: 'report:read' })
  }
  if (auth.can('ai:chat')) {
    items.push({ path: '/ai', label: '护理助手', icon: 'sparkle', group: '智能', permission: 'ai:chat' })
  }
  if (auth.can('knowledge:read')) {
    items.push({ path: '/knowledge', label: '知识库', icon: 'book', group: '智能', permission: 'knowledge:read' })
  }
  return items.filter((item) => auth.can(item.permission))
})

const groupedNav = computed(() => {
  const map = new Map<string, NavItem[]>()
  navItems.value.forEach((item) => {
    const list = map.get(item.group) ?? []
    list.push(item)
    map.set(item.group, list)
  })
  return [...map.entries()]
})

const activePath = computed(() => {
  const match = navItems.value.find((item) => route.path.startsWith(item.path))
  return match?.path ?? ''
})

const roleLabel = computed(() => {
  if (auth.isSupervisor) return '护理主管'
  if (auth.isCaregiver) return '护理员'
  if (auth.isAdmin) return '系统管理员'
  return '用户'
})

const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 11) return '早上好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})

const todayLabel = computed(() => {
  const now = new Date()
  const weekdays = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  return `${now.getMonth() + 1}月${now.getDate()}日 · ${weekdays[now.getDay()]}`
})

const initial = computed(() => auth.me?.displayName?.slice(0, 1) ?? '?')

const userMenuOpen = ref(false)

function toggleUserMenu() {
  userMenuOpen.value = !userMenuOpen.value
}

function closeUserMenu() {
  userMenuOpen.value = false
}

async function handleLogout() {
  closeUserMenu()
  try {
    await ElMessageBox.confirm('退出后需要重新登录。', '确认退出登录？', {
      confirmButtonText: '退出登录', cancelButtonText: '再想想'
    })
  } catch {
    return
  }
  await auth.logout()
  router.push('/login')
}

onBeforeUnmount(closeUserMenu)
</script>

<template>
  <div class="shell" @click="closeUserMenu">
    <aside class="aside">
      <div class="brand">
        <div class="brand-mark">智</div>
        <div class="brand-text">
          <div class="brand-name">智颐云护</div>
          <div class="brand-sub">和孝养老 · Care OS</div>
        </div>
      </div>

      <nav class="nav">
        <div v-for="[group, items] in groupedNav" :key="group" class="nav-group">
          <div class="nav-group-label">{{ group }}</div>
          <router-link
            v-for="item in items"
            :key="item.path"
            :to="item.path"
            class="nav-item"
            :class="{ active: item.path === activePath }"
          >
            <span class="nav-icon"><ZyIcon :name="item.icon" :size="17" /></span>
            <span class="nav-label">{{ item.label }}</span>
          </router-link>
        </div>
      </nav>

      <div class="aside-foot">
        <div class="care-note">
          <div class="care-note-icon"><ZyIcon name="pulse" :size="16" /></div>
          <div>
            <div class="care-note-title">照护连续性</div>
            <div class="care-note-text">任务可追溯、记录可回看</div>
          </div>
        </div>
      </div>
    </aside>

    <div class="body">
      <header class="header">
        <div class="header-left">
          <span class="crumb">{{ greeting }}，{{ auth.me?.displayName }}</span>
          <span class="crumb-loc">{{ route.meta.title ?? '工作台' }}</span>
        </div>

        <div class="header-right">
          <div class="today">{{ todayLabel }}</div>
          <div class="who" @click.stop>
            <button class="who-btn" type="button" @click="toggleUserMenu">
              <span class="avatar">{{ initial }}</span>
              <span class="who-text">
                <span class="who-name">{{ auth.me?.displayName }}</span>
                <span class="who-role">{{ roleLabel }}</span>
              </span>
            </button>
            <transition name="pop">
              <div v-if="userMenuOpen" class="user-pop">
                <div class="user-pop-head">
                  <div class="user-pop-name">{{ auth.me?.displayName }}</div>
                  <div class="muted">{{ auth.me?.username }} · {{ roleLabel }}</div>
                </div>
                <button class="user-pop-item" type="button" @click="handleLogout">
                  <ZyIcon name="logout" :size="16" />
                  退出登录
                </button>
              </div>
            </transition>
          </div>
        </div>
      </header>

      <main class="main">
        <router-view v-slot="{ Component }">
          <transition name="page-fade" mode="out-in">
            <component :is="Component" :key="route.path" />
          </transition>
        </router-view>
      </main>
    </div>
  </div>
</template>

<style scoped>
.shell {
  height: 100%;
  display: flex;
  gap: 14px;
  padding: 14px;
  background:
    radial-gradient(900px 420px at 8% -6%, #f2f0fa 0%, transparent 62%),
    radial-gradient(760px 380px at 100% 0%, #e4e9fb 0%, transparent 58%),
    var(--zyyh-bg);
  overflow: hidden;
}

/* ---------- 侧栏 ---------- */

.aside {
  width: 232px;
  flex: none;
  display: flex;
  flex-direction: column;
  background: rgba(255, 255, 255, .82);
  backdrop-filter: blur(18px);
  border: 1px solid rgba(255, 255, 255, .9);
  border-radius: 28px;
  box-shadow: var(--zyyh-shadow-card);
  padding: 20px 14px 14px;
  overflow-y: auto;
}

.brand { display: flex; gap: 11px; align-items: center; padding: 0 6px 22px; }
.brand-mark {
  width: 40px; height: 40px; border-radius: 14px; flex: none;
  display: grid; place-items: center;
  background: linear-gradient(150deg, #2b2836 0%, #17161c 100%);
  color: #fff; font-weight: 650; font-size: 16px;
  box-shadow: 0 10px 18px -12px rgba(23, 22, 28, .8);
}
.brand-name { font-weight: 650; font-size: 15px; letter-spacing: -.01em; }
.brand-sub { font-size: 10.5px; color: var(--zyyh-muted); margin-top: 1px; letter-spacing: .04em; }

.nav { display: flex; flex-direction: column; gap: 18px; flex: 1; }
.nav-group { display: flex; flex-direction: column; gap: 3px; }
.nav-group-label {
  font-size: 10.5px; color: var(--zyyh-faint); font-weight: 500;
  padding: 0 12px 6px; letter-spacing: .08em;
}

.nav-item {
  display: flex; align-items: center; gap: 10px;
  height: 38px; padding: 0 11px; border-radius: 13px;
  color: var(--zyyh-ink-2); font-size: 13.5px; text-decoration: none;
  transition: background .16s var(--zyyh-ease), color .16s var(--zyyh-ease);
}
.nav-icon { color: var(--zyyh-muted); display: grid; place-items: center; transition: color .16s var(--zyyh-ease); }
.nav-item:hover { background: var(--zyyh-bg-2); color: var(--zyyh-ink); }
.nav-item:hover .nav-icon { color: var(--zyyh-ink-2); }
.nav-item.active {
  background: #17161c; color: #fff; font-weight: 550;
  box-shadow: 0 12px 22px -16px rgba(23, 22, 28, .9);
}
.nav-item.active .nav-icon { color: #fff; }

.aside-foot { margin-top: 16px; }
.care-note {
  display: flex; gap: 10px; align-items: center;
  background: linear-gradient(160deg, #f4f1fd 0%, #e6e1f9 100%);
  border-radius: 16px; padding: 12px; color: var(--zyyh-lilac-ink);
}
.care-note-icon {
  width: 30px; height: 30px; border-radius: 10px; flex: none;
  display: grid; place-items: center; background: rgba(255, 255, 255, .8);
}
.care-note-title { font-size: 12px; font-weight: 600; color: var(--zyyh-ink); }
.care-note-text { font-size: 10.5px; color: var(--zyyh-muted); margin-top: 1px; }

/* ---------- 右侧 ---------- */

.body { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 8px; }

.header {
  display: flex; align-items: center; justify-content: space-between;
  gap: 16px; padding: 4px 18px 6px 8px; min-height: 60px;
}
.header-left { display: flex; align-items: baseline; gap: 10px; min-width: 0; }
.crumb { font-size: 19px; font-weight: 650; letter-spacing: -.02em; white-space: nowrap; }
.crumb-loc { font-size: 12.5px; color: var(--zyyh-muted); white-space: nowrap; }

.header-right { display: flex; align-items: center; gap: 12px; }
.today { font-size: 12.5px; color: var(--zyyh-muted); white-space: nowrap; }

.who { position: relative; }
.who-btn {
  display: flex; align-items: center; gap: 9px; font-family: inherit;
  background: #fff; border: 1px solid rgba(255, 255, 255, .9);
  border-radius: 999px; padding: 5px 14px 5px 5px; cursor: pointer;
  box-shadow: var(--zyyh-shadow-card);
  transition: transform .16s var(--zyyh-ease);
}
.who-btn:hover { transform: translateY(-1px); }
.avatar {
  width: 32px; height: 32px; border-radius: 50%; display: grid; place-items: center;
  background: linear-gradient(150deg, #c9c2f4 0%, #8f86e6 100%);
  color: #fff; font-weight: 600; font-size: 13px; flex: none;
}
.who-text { display: flex; flex-direction: column; align-items: flex-start; line-height: 1.25; }
.who-name { font-size: 13px; font-weight: 600; color: var(--zyyh-ink); }
.who-role { font-size: 10.5px; color: var(--zyyh-muted); }

.user-pop {
  position: absolute; right: 0; top: calc(100% + 8px); z-index: 30;
  width: 208px; background: #fff; border-radius: 18px; padding: 8px;
  border: 1px solid var(--zyyh-line-soft);
  box-shadow: var(--zyyh-shadow-float);
}
.user-pop-head { padding: 8px 10px 10px; border-bottom: 1px solid var(--zyyh-line-soft); }
.user-pop-name { font-size: 13.5px; font-weight: 600; }
.user-pop-item {
  margin-top: 6px; width: 100%; display: flex; align-items: center; gap: 8px;
  background: none; border: none; cursor: pointer; font-family: inherit;
  color: var(--zyyh-danger); font-size: 13px; padding: 9px 10px; border-radius: 12px;
}
.user-pop-item:hover { background: var(--zyyh-rose-soft); }

.pop-enter-active, .pop-leave-active { transition: opacity .14s var(--zyyh-ease), transform .14s var(--zyyh-ease); }
.pop-enter-from, .pop-leave-to { opacity: 0; transform: translateY(-4px); }

.main { flex: 1; overflow-y: auto; overflow-x: hidden; padding-top: 6px; }

@media (max-width: 960px) {
  .shell { padding: 8px; gap: 8px; }
  .aside { width: 76px; padding: 16px 10px; }
  .brand-text, .nav-label, .nav-group-label, .care-note { display: none; }
  .nav-item { justify-content: center; padding: 0; }
  .today { display: none; }
  .main { padding-top: 2px; }
}

/* 窄屏：侧栏变成顶部胶囊条 */
@media (max-width: 720px) {
  .shell { flex-direction: column; }
  .aside {
    width: 100%; flex-direction: row; align-items: center; gap: 6px;
    padding: 8px; border-radius: 22px; overflow-x: auto; overflow-y: hidden;
  }
  .brand { padding: 0; }
  .brand-mark { width: 34px; height: 34px; border-radius: 12px; font-size: 14px; }
  .nav { flex-direction: row; gap: 4px; }
  .nav-group { flex-direction: row; gap: 4px; }
  .nav-item { width: 38px; height: 38px; flex: none; }
  .aside-foot { display: none; }
  .header { min-height: 52px; padding: 0 4px; }
  .crumb { font-size: 16px; }
  .crumb-loc { display: none; }
  .who-text { display: none; }
  .who-btn { padding: 4px; }
  .main { overflow-x: hidden; }
}
</style>
