<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import ZyIcon from '@/shared/components/ZyIcon.vue'

const auth = useAuthStore()
const now = ref(new Date())
let timer: number | null = null

const moduleRows = [
  { module: 'Java 业务服务', detail: 'Spring Boot 3.3 · MyBatis-Plus · Flyway 迁移', state: '运行中', icon: 'server' },
  { module: '会话与缓存', detail: 'Spring Session + Redis 7.2 · CSRF Cookie', state: '运行中', icon: 'shield' },
  { module: '数据库', detail: 'MySQL 8.0 · 单库 22 张业务表', state: '运行中', icon: 'grid' },
  { module: '前端', detail: 'Vue 3 · Element Plus · ECharts 6', state: '运行中', icon: 'home' },
  { module: 'AI 服务', detail: 'FastAPI + LangGraph（规划中）', state: '未启用', icon: 'sparkle' }
]

const clock = computed(() => {
  const d = now.value
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
})

const dateLabel = computed(() => {
  const d = now.value
  const weekdays = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日 ${weekdays[d.getDay()]}`
})

const roleLabel = computed(() => {
  if (auth.isSupervisor) return '护理主管'
  if (auth.isCaregiver) return '护理员'
  if (auth.isAdmin) return '系统管理员'
  return '用户'
})

const runningCount = computed(() => moduleRows.filter((m) => m.state === '运行中').length)

onMounted(() => {
  timer = window.setInterval(() => (now.value = new Date()), 1000)
})
onBeforeUnmount(() => {
  if (timer) window.clearInterval(timer)
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">系统概览</h2>
        <div class="page-sub">运行组件与当前账号的权限边界</div>
      </div>
    </div>

    <div class="sys-hero">
      <div class="clock-card">
        <div class="clock-time">{{ clock }}</div>
        <div class="clock-date">{{ dateLabel }}</div>
        <div class="clock-tags">
          <span class="clock-tag"><i class="dot ok" />{{ runningCount }} 个组件运行中</span>
          <span class="clock-tag">系统管理员视角</span>
        </div>
      </div>

      <div class="panel account-card">
        <div class="account-head">
          <span class="account-avatar">{{ auth.me?.displayName?.slice(0, 1) ?? '?' }}</span>
          <div>
            <div class="account-name">{{ auth.me?.displayName }}</div>
            <div class="muted">{{ auth.me?.username }} · {{ roleLabel }}</div>
          </div>
        </div>
        <div class="account-roles">
          <el-tag v-for="r in auth.me?.roles ?? []" :key="r" size="small">{{ r }}</el-tag>
        </div>
        <div class="perm-title">已授予权限 {{ auth.me?.permissions.length ?? 0 }} 项</div>
        <div class="perm-list">
          <span v-for="p in auth.me?.permissions ?? []" :key="p" class="perm">{{ p }}</span>
        </div>
      </div>
    </div>

    <div class="panel module-panel">
      <div class="panel-head">
        <span>运行组件</span>
        <span class="head-note">静态登记 · 非实时探活</span>
      </div>
      <div class="module-list">
        <div v-for="m in moduleRows" :key="m.module" class="module-row">
          <span class="module-icon"><ZyIcon :name="m.icon" :size="16" /></span>
          <div class="module-text">
            <div class="module-name">{{ m.module }}</div>
            <div class="module-detail">{{ m.detail }}</div>
          </div>
          <span class="module-state" :class="m.state === '运行中' ? 'on' : 'off'">{{ m.state }}</span>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.sys-hero { display: grid; grid-template-columns: 1.2fr 1fr; gap: 16px; margin-bottom: 16px; }
@media (max-width: 900px) { .sys-hero { grid-template-columns: 1fr; } }

.clock-card {
  border-radius: var(--zyyh-radius-xl);
  padding: 24px 26px;
  background:
    radial-gradient(420px 220px at 85% 10%, rgba(178, 168, 255, .35) 0%, transparent 60%),
    linear-gradient(155deg, #2a2735 0%, #17161c 100%);
  color: #fff;
  display: flex; flex-direction: column; justify-content: center;
  box-shadow: var(--zyyh-shadow-card);
}
.clock-time { font-size: 44px; font-weight: 600; letter-spacing: -.03em; font-variant-numeric: tabular-nums; line-height: 1; }
.clock-date { font-size: 12.5px; color: rgba(255, 255, 255, .6); margin-top: 8px; }
.clock-tags { display: flex; gap: 8px; margin-top: 18px; flex-wrap: wrap; }
.clock-tag {
  display: inline-flex; align-items: center; gap: 6px;
  font-size: 11px; color: rgba(255, 255, 255, .8);
  background: rgba(255, 255, 255, .1); border-radius: 999px; padding: 5px 11px;
}
.dot { width: 6px; height: 6px; border-radius: 50%; display: inline-block; }
.dot.ok { background: #5fd6a8; box-shadow: 0 0 0 3px rgba(95, 214, 168, .2); }

.account-card { padding: 20px 22px; }
.account-head { display: flex; align-items: center; gap: 12px; }
.account-avatar {
  width: 44px; height: 44px; border-radius: 16px; flex: none;
  display: grid; place-items: center; font-size: 17px; font-weight: 650; color: #fff;
  background: linear-gradient(150deg, #b7aef4 0%, #7f72e0 100%);
}
.account-name { font-weight: 650; font-size: 15px; }
.account-roles { display: flex; gap: 6px; margin-top: 14px; flex-wrap: wrap; }
.perm-title { color: var(--zyyh-muted); font-size: 11.5px; margin: 16px 0 8px; }
.perm-list { display: flex; flex-wrap: wrap; gap: 5px; }
.perm {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 10.5px;
  background: var(--zyyh-bg-2); color: var(--zyyh-ink-2);
  border-radius: 7px; padding: 3px 8px;
}

.module-panel { padding-bottom: 8px; }
.head-note { font-size: 11.5px; font-weight: 400; color: var(--zyyh-muted); }
.module-list { display: grid; }
.module-row {
  display: flex; align-items: center; gap: 13px;
  padding: 13px 22px; border-top: 1px solid var(--zyyh-line-soft);
}
.module-row:first-child { border-top: none; }
.module-icon {
  width: 34px; height: 34px; border-radius: 12px; flex: none;
  display: grid; place-items: center;
  background: var(--zyyh-bg-2); color: var(--zyyh-lilac-ink);
}
.module-text { flex: 1; min-width: 0; }
.module-name { font-size: 13.5px; font-weight: 600; }
.module-detail { font-size: 12px; color: var(--zyyh-muted); margin-top: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.module-state { display: inline-flex; align-items: center; gap: 6px; font-size: 12px; }
.module-state::before { content: ''; width: 6px; height: 6px; border-radius: 50%; background: var(--zyyh-faint); }
.module-state.on::before { background: #3d9c78; box-shadow: 0 0 0 3px rgba(61, 156, 120, .14); }

.muted { color: var(--zyyh-muted); font-size: 12px; }
</style>
