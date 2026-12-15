<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { getRoleLabel } from '@/router/navigation'
import UiIcon from '@/ui/components/UiIcon.vue'
import { useSystemOverview } from '@/features/dashboard/composables/useSystemOverview'
const { summary, error, pending, load } = useSystemOverview()
const auth = useAuthStore()
const now = ref(new Date())
const timer = setInterval(() => (now.value = new Date()), 1000)
onBeforeUnmount(() => clearInterval(timer))
const clock = computed(() => now.value.toLocaleTimeString('zh-CN', { hour12: false }))
const date = computed(
  () =>
    `${now.value.getFullYear()}年${now.value.getMonth() + 1}月${now.value.getDate()}日 周${'日一二三四五六'[now.value.getDay()]}`
)
const resources = computed(() => [
  { name: '启用账号', icon: 'users', value: summary.value?.activeUsers, unit: '个' },
  { name: '楼栋', icon: 'building', value: summary.value?.buildings, unit: '栋' },
  {
    name: '启用床位',
    icon: 'bed',
    value: summary.value?.enabledBeds,
    unit: '张',
    to: auth.can('facility:manage') ? '/beds' : undefined
  },
  {
    name: '已发布文档',
    icon: 'book',
    value: summary.value?.publishedDocuments,
    unit: '份',
    to: auth.can('knowledge:manage') || auth.can('knowledge:read') ? '/knowledge' : undefined
  }
])
const modules = [
  { name: '账号与权限', icon: 'shield', desc: '服务端会话与三角色权限校验', scope: '管理员' },
  { name: '床位结构', icon: 'building', desc: '楼栋、楼层、房间与床位结构维护', scope: '管理员 · 护理主管' },
  { name: '护理业务', icon: 'heart', desc: '老人档案、入住、护理计划与执行记录', scope: '护理主管 · 护理员' },
  { name: '知识库', icon: 'book', desc: '护理文档阅读、版本维护与发布', scope: '按知识库权限' },
  { name: '护理助手与报告', icon: 'sparkles', desc: '护理知识问答、业务查询与报告分析', scope: '护理主管 · 护理员' }
]
</script>
<template>
  <div class="page-stack system-page">
    <header class="page-heading">
      <div>
        <h1>系统概览</h1>
      </div>
      <div class="actions">
        <span class="badge"><UiIcon name="shield" :size="13" />{{ getRoleLabel(auth) }}</span>
        <button class="btn icon-btn" :disabled="pending" aria-label="刷新资源统计" @click="load">
          <UiIcon name="refresh" :size="18" />
        </button>
      </div>
    </header>
    <p v-if="error" role="alert" class="error-state">
      {{ error }} <button class="btn small" @click="load">重试</button>
    </p>
    <section class="system-resources" aria-label="系统资源" :aria-busy="pending">
      <component
        :is="summary && resource.to ? RouterLink : 'article'"
        v-for="resource in resources"
        :key="resource.icon"
        :to="summary ? resource.to : undefined"
        class="resource-card"
      >
        <span class="avatar"><UiIcon :name="resource.icon" :size="18" /></span>
        <div>
          <span>{{ resource.name }}</span><strong class="ui-value" :key="resource.value"
            >{{ resource.value ?? '—' }}<small>{{ resource.unit }}</small></strong
          >
        </div>
        <UiIcon v-if="summary && resource.to" name="arrow-up-right" :size="16" />
      </component>
    </section>
    <section class="system-grid">
      <article class="panel account-panel">
        <div class="account-identity">
          <span class="avatar">{{ auth.me?.displayName.slice(0, 1) }}</span>
          <div>
            <h2>{{ auth.me?.displayName }}</h2>
            <p>@{{ auth.me?.username }} · {{ getRoleLabel(auth) }}</p>
          </div>
        </div>
        <div class="account-roles">
          <span v-for="role in auth.me?.roles" :key="role" class="badge">{{ role }}</span>
        </div>
        <p class="account-note">所有访问仍由服务端逐接口校验</p>
      </article>
      <article class="panel clock-panel">
        <div class="clock-head"><UiIcon name="clock" :size="17" />{{ getRoleLabel(auth) }}视角</div>
        <div class="clock-main">
          <time class="clock-time">{{ clock }}</time>
          <p>{{ date }}</p>
        </div>
      </article>
    </section>
    <section class="panel">
      <header class="panel-head">
        <div>
          <h2>平台功能</h2>
          <p>平台已实现能力的静态登记，不代表实时服务运行状态</p>
        </div>
        <UiIcon name="grid" :size="22" />
      </header>
      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>功能模块</th>
              <th>主要能力</th>
              <th>开放范围</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="module in modules" :key="module.name">
              <td>
                <span class="module-name"
                  ><span class="avatar"><UiIcon :name="module.icon" :size="18" /></span>{{ module.name }}</span
                >
              </td>
              <td class="muted">{{ module.desc }}</td>
              <td>
                <span class="badge">{{ module.scope }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
    <section class="panel">
      <header class="panel-head permission-heading">
        <h2>当前账号权限</h2>
        <span class="badge">{{ auth.me?.permissions.length ?? 0 }} 项</span>
      </header>
      <div v-if="auth.me?.permissions.length" class="permission-list" tabindex="0" aria-label="当前账号权限列表">
        <span v-for="permission in auth.me.permissions" :key="permission" class="permission"
          ><UiIcon name="check" :size="13" />{{ permission }}</span
        >
      </div>
      <p v-else class="permission-empty muted">当前账号暂无权限记录</p>
    </section>
  </div>
</template>
<style scoped>
.system-page {
  gap: 16px;
}
.system-page .panel {
  padding: 18px;
  border-radius: 16px;
}
.system-resources {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}
.resource-card {
  display: flex;
  gap: 12px;
  align-items: center;
  position: relative;
  background: #e2eef7;
  padding: 14px 16px;
  border: 1px solid #dce5ee;
  border-radius: 14px;
  font-size: 13px;
  transition:
    transform var(--ui-motion-base) var(--ui-ease-out),
    border-color var(--ui-motion-fast),
    box-shadow var(--ui-motion-fast);
}
.resource-card:nth-child(2) {
  background: #e7edf8;
}
.resource-card:nth-child(3) {
  background: #f6f5ed;
}
.resource-card:nth-child(4) {
  background: #eaf2ef;
}
.resource-card .avatar {
  background: #ffffffad;
  height: 36px;
  width: 36px;
  border-radius: 12px;
  color: var(--ui-blue);
}
.resource-card strong {
  display: block;
  font-size: 26px;
  font-variant-numeric: tabular-nums;
  margin-top: 3px;
}
.resource-card small {
  font-size: 12px;
  font-weight: 400;
  margin-left: 6px;
}
.resource-card > svg {
  color: var(--ui-blue);
  position: absolute;
  right: 14px;
  top: 14px;
  transition: transform var(--ui-motion-base) var(--ui-ease-out);
}
.system-resources a:is(:hover, :focus-visible) {
  text-decoration: none;
  border-color: var(--ui-blue);
  box-shadow: 0 6px 18px #36536b12;
}
@media (prefers-reduced-motion: no-preference) {
  a.resource-card:is(:hover, :focus-visible) {
    transform: translateY(-2px);
  }
  .resource-card:is(:hover, :focus-visible) > svg {
    transform: translate(2px, -2px);
  }
}
@media (max-width: 1100px) {
  .system-resources {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 520px) {
  .resource-card {
    padding: 12px;
    gap: 8px;
    font-size: 12px;
  }
  .resource-card .avatar {
    width: 26px;
    height: 26px;
  }
  .resource-card > svg {
    right: 6px;
    top: 8px;
  }
}
.system-grid {
  display: grid;
  grid-template-columns: 1.35fr 1fr;
  gap: 16px;
}
.account-panel {
  background: linear-gradient(120deg, #fff, #eff6fb);
}
.account-identity {
  display: flex;
  gap: 14px;
  align-items: center;
  margin: 0 0 12px;
}
.account-identity .avatar {
  width: 52px;
  height: 52px;
  font-size: 21px;
  background: #dceaf5;
  color: var(--ui-muted);
  border: 4px solid #fff;
}
.account-identity h2 {
  font-size: 19px;
}
.account-identity p {
  font-size: 12px;
  color: var(--ui-muted);
  margin-top: 6px;
}
.account-roles {
  display: flex;
  gap: 8px;
  margin-left: 66px;
}
.account-note {
  font-size: 12px;
  color: var(--ui-muted);
  margin-top: 14px;
}
.clock-panel {
  background: linear-gradient(120deg, #e8eff7, #f6f7f0);
}
.clock-head {
  display: flex;
  gap: 8px;
  align-items: center;
  font-size: 12px;
  color: var(--ui-muted);
}
.clock-main {
  margin: 14px 0 0;
}
.clock-time {
  font-size: 40px;
  font-weight: 400;
  letter-spacing: -1px;
  font-variant-numeric: tabular-nums;
}
.clock-main p {
  font-size: 12px;
  color: var(--ui-muted);
  margin-top: 6px;
}
.module-name {
  display: flex;
  align-items: center;
  gap: 14px;
}
.module-name .avatar {
  width: 36px;
  height: 36px;
}
.permission-list {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  max-height: 180px;
  overflow: auto;
}
.permission {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  padding: 8px 11px;
  background: #f3f7fa;
  color: var(--ui-muted);
  border-radius: 10px;
}
.table-wrap th {
  font-size: 12px;
}
.table-wrap td {
  font-size: 12px;
}
@media (max-width: 700px) {
  .page-heading {
    flex-direction: row;
    align-items: center;
    flex-wrap: wrap;
  }
  .system-grid {
    grid-template-columns: 1fr;
  }
  .clock-time {
    font-size: 40px;
  }
}
</style>
