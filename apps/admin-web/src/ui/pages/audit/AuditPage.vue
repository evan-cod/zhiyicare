<script setup lang="ts">
import { revealListStart } from '@/ui/composables/interaction'
import { computed } from 'vue'
import { useAudit } from '@/features/audit/useAudit'
import { useAuthStore } from '@/stores/auth'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
import UiDrawer from '@/ui/components/UiDrawer.vue'
const auth = useAuthStore()
const { query, rows, page, pages, total, busy, error, selected, search, reset, load } = useAudit()
const clinical = {
  RESIDENT_CREATE: '新建档案',
  RESIDENT_UPDATE: '修改档案',
  ADMISSION_DISCHARGE: '办理退住',
  CARE_TASK_START: '开始任务',
  CARE_TASK_COMPLETE: '完成任务',
  CARE_TASK_CANCEL: '取消任务',
  CARE_TASK_REOPEN: '重开任务',
  CARE_TASK_REASSIGN: '改派任务',
  CARE_TASK_CORRECTION: '更正记录'
}
const facility = { FACILITY_CONFIG_CREATE: '新增设施', BED_STATUS_CHANGE: '床位状态变更' }
const actions = computed<Record<string, string>>(() => ({
  ...(!auth.isAdmin ? clinical : {}),
  ...(!auth.isCaregiver ? facility : {})
}))
const objects: Record<string, string> = {
  RESIDENT: '老人档案',
  ADMISSION: '入住记录',
  CARE_TASK: '护理任务',
  BUILDING: '楼栋',
  FLOOR: '楼层',
  ROOM: '房间',
  BED: '床位',
  USER: '账号',
  ROLE: '角色',
  SYSTEM_CONFIG: '系统配置'
}
const results: Record<string, string> = { SUCCESS: '成功', DENIED: '已拒绝', FAILED: '失败' }
const states: Record<string, string> = {
  PENDING: '待执行',
  IN_PROGRESS: '执行中',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
  ACTIVE: '在册',
  LEFT: '已离开',
  DISCHARGED: '已退住',
  ARCHIVED: '已归档',
  ENABLED: '启用',
  DISABLED: '停用'
}
const time = (value: string) => new Date(value).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })
</script>
<template>
  <div class="page-stack">
    <header class="page-heading">
      <div>
        <h1>操作记录</h1>
        <p>
          {{
            auth.isAdmin
              ? '查看系统配置与设施变更。'
              : auth.isSupervisor
                ? '查看全机构已登记的档案、护理任务与设施变更。'
                : '仅显示本人对当前负责老人的操作。'
          }}
        </p>
      </div>
      <button class="btn" :disabled="busy" @click="load(page)"><UiIcon name="refresh" :size="16" />刷新</button>
    </header>
    <form class="panel filters" @submit.prevent="search">
      <label class="field"
        >操作类型<select v-model="query.action">
          <option value="">全部操作</option>
          <option v-for="(label, key) in actions" :key="key" :value="key">{{ label }}</option>
        </select></label
      >
      <label class="field"
        >结果<select v-model="query.result">
          <option value="">全部结果</option>
          <option v-for="(label, key) in results" :key="key" :value="key">{{ label }}</option>
        </select></label
      >
      <label class="field">开始日期<input v-model="query.start" type="date" /></label
      ><label class="field">结束日期<input v-model="query.end" type="date" /></label>
      <label v-if="!auth.isCaregiver" class="field"
        >操作人编号<input
          v-model.trim="query.actorId"
          inputmode="numeric"
          pattern="[1-9][0-9]*"
          maxlength="18"
          placeholder="全部"
      /></label>
      <label class="field"
        >对象编号<input
          v-model.trim="query.objectId"
          inputmode="numeric"
          pattern="[1-9][0-9]*"
          maxlength="18"
          placeholder="全部"
      /></label>
      <div class="toolbar">
        <button type="submit" class="btn primary" :disabled="busy">查询</button
        ><button class="btn" type="button" @click="reset">重置</button>
      </div>
    </form>
    <section class="panel">
      <header class="panel-head">
        <h2>变更明细</h2>
        <span class="muted">{{ busy || error ? '—' : total }} 条记录</span>
      </header>
      <p v-if="error" class="error-state" role="alert">
        {{ error }}<button class="btn small" @click="search">重试</button>
      </p>
      <div v-else-if="busy" class="empty-state" role="status" aria-busy="true">正在查询记录…</div>
      <div v-else-if="!rows.length" class="empty-state">
        <UiIcon name="history" :size="38" />
        <h3>暂无符合条件的记录</h3>
        <p>新的操作会按时间倒序显示。历史操作不会自动补录。</p>
      </div>
      <template v-else
        ><div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>操作时间（北京时间）</th>
                <th>操作人</th>
                <th>操作</th>
                <th>对象</th>
                <th>结果</th>
                <th>详情</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="r in rows" :key="r.id">
                <td>{{ time(r.createdAt) }}</td>
                <td>{{ r.actorId === String(auth.me?.id) ? '本人' : r.actorId ? '#' + r.actorId : '系统' }}</td>
                <td>{{ actions[r.action] ?? r.action }}</td>
                <td>{{ objects[r.objectType] ?? r.objectType }} #{{ r.objectId }}</td>
                <td>
                  <UiStatus :label="results[r.result] ?? r.result" :tone="r.result === 'SUCCESS' ? 'jade' : 'amber'" />
                </td>
                <td><button class="btn small" @click="selected = r">查看变更</button></td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="pagination" @click="revealListStart">
          <button class="btn small" :disabled="page <= 1" @click="load(page - 1)">上一页</button>{{ page }} / {{ pages
          }}<button class="btn small" :disabled="page >= pages" @click="load(page + 1)">下一页</button>
        </div></template
      >
    </section>
    <UiDrawer :open="!!selected" title="操作详情" @close="selected = undefined"
      ><div v-if="selected" class="page-stack detail">
        <h2>{{ actions[selected.action] ?? selected.action }}</h2>
        <p>{{ time(selected.createdAt) }} · {{ results[selected.result] }}</p>
        <p>对象 {{ objects[selected.objectType] ?? selected.objectType }} #{{ selected.objectId }}</p>
        <p>操作人 {{ selected.actorId ?? '系统' }}</p>
        <p v-if="selected.detail?.fromStatus || selected.detail?.toStatus">
          状态 {{ states[selected.detail.fromStatus ?? ''] ?? '—' }} →
          {{ states[selected.detail.toStatus ?? ''] ?? '—' }}
        </p>
        <p v-if="selected.detail?.toVersion != null">
          版本 {{ selected.detail.fromVersion ?? '—' }} → {{ selected.detail.toVersion }}
        </p>
        <p>记录编号 {{ selected.id }}</p>
        <p>请求编号 {{ selected.traceId || '—' }}</p>
      </div></UiDrawer
    >
  </div>
</template>
<style scoped>
.filters {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  align-items: end;
  gap: 15px;
}
.filters .field {
  min-width: 0;
}
.filters input,
.filters select {
  width: 100%;
  min-width: 0;
  font-size: 14px;
}
.panel-head span {
  font-size: 13px;
}
.detail {
  overflow-wrap: anywhere;
}
.table-wrap {
  white-space: nowrap;
}
</style>
