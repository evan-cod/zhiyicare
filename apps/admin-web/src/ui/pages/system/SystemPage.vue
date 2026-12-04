<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { getRoleLabel } from '@/router/navigation'
import UiIcon from '@/ui/components/UiIcon.vue'
const auth = useAuthStore()
const now = ref(new Date())
const timer = setInterval(() => (now.value = new Date()), 1000)
onBeforeUnmount(() => clearInterval(timer))
const clock = computed(() => now.value.toLocaleTimeString('zh-CN', { hour12: false }))
const date = computed(
  () =>
    `${now.value.getFullYear()}年${now.value.getMonth() + 1}月${now.value.getDate()}日 周${'日一二三四五六'[now.value.getDay()]}`
)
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
        <p>查看当前账号、访问范围与平台功能。</p>
      </div>
      <span class="badge"><UiIcon name="shield" :size="13" />{{ getRoleLabel(auth) }}</span>
    </header>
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
  .system-grid {
    grid-template-columns: 1fr;
  }
  .clock-time {
    font-size: 40px;
  }
}
</style>
