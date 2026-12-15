<script setup lang="ts">
import { vSlidingSelection } from '@/ui/composables/interaction'
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useResidentDetail } from '@/features/residents/composables/useResidentDetail'
import { useAuthStore } from '@/stores/auth'
import { residentStatus, careLevel, statusOf } from '@/shared/constants/status'
import { formatDateTime } from '@/shared/types'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
import UiModal from '@/ui/components/UiModal.vue'
import ResidentFormModal from './components/ResidentFormModal.vue'
const route = useRoute()
const auth = useAuthStore()
const tab = ref('profile')
const editing = ref(false)
const {
  resident,
  loading,
  errorText,
  admissions,
  admissionsLoading,
  admissionsError,
  admissionsLoaded,
  currentAdmission,
  caregivers,
  caregiversLoading,
  caregiversError,
  assignVisible,
  selectedCaregiver,
  assigning,
  assignmentError,
  canManageAssignments,
  load,
  loadAdmissions,
  openAssign,
  closeAssign,
  assignCaregiver
} = useResidentDetail(() => Number(route.params.id))
const uniqueCaregiverCount = computed(
  () => new Set(resident.value?.caregivers.map((person) => person.caregiverId)).size
)
const age = computed(() => {
  if (!resident.value?.birthDate) return '年龄未登记'
  const born = new Date(resident.value.birthDate)
  const now = new Date()
  let years = now.getFullYear() - born.getFullYear()
  if (now.getMonth() < born.getMonth() || (now.getMonth() === born.getMonth() && now.getDate() < born.getDate()))
    years--
  return `${years} 岁`
})
const gender = computed(() => ({ MALE: '男', FEMALE: '女', OTHER: '未说明' })[resident.value?.gender ?? 'OTHER'])
function saved() {
  editing.value = false
  void load()
}
</script>
<template>
  <div class="page-stack">
    <div class="detail-breadcrumb">
      <RouterLink to="/residents">老人档案</RouterLink><span>/</span><span>{{ resident?.name || '详情' }}</span>
    </div>
    <div v-if="errorText" class="error-state" role="alert">
      {{ errorText }} <button class="btn small" @click="load">重试</button>
    </div>
    <div v-if="loading" class="empty-state" role="status" aria-busy="true">正在加载档案…</div>
    <template v-else-if="resident">
      <header class="profile-banner">
        <span class="profile-avatar">{{ resident.name.slice(-2) }}</span>
        <div class="profile-name">
          <h1>{{ resident.name }}</h1>
          <p>
            {{ gender }} · {{ age }} <span>{{ resident.residentNo }}</span>
          </p>
        </div>
        <div class="profile-actions">
          <UiStatus :value="resident.status" :map="residentStatus" /><button
            v-if="auth.can('resident:write')"
            class="btn primary"
            @click="editing = true"
          >
            <UiIcon name="edit" /> 编辑档案
          </button>
        </div>
      </header>
      <nav v-sliding-selection class="tabs profile-tabs" aria-label="档案信息">
        <button :aria-pressed="tab === 'profile'" :class="{ active: tab === 'profile' }" @click="tab = 'profile'">
          个人资料</button
        ><button :aria-pressed="tab === 'care'" :class="{ active: tab === 'care' }" @click="tab = 'care'">
          照护与联系</button
        ><button :aria-pressed="tab === 'history'" :class="{ active: tab === 'history' }" @click="tab = 'history'">
          入住记录 <span>{{ admissions.length }}</span>
        </button>
      </nav>
      <div class="profile-metrics">
        <article>
          <div><UiIcon name="heart" /><span>护理等级</span></div>
          <strong>{{ statusOf(careLevel, resident.careLevel).label }}</strong>
        </article>
        <article>
          <div><UiIcon name="bed" /><span>当前床位</span></div>
          <strong class="bed-value">{{
            admissionsLoading
              ? '加载中…'
              : admissionsError
                ? '暂不可用'
                : currentAdmission?.bedLabel || (admissionsLoaded ? '未入住' : '—')
          }}</strong>
        </article>
        <article>
          <div><UiIcon name="users" /><span>照护团队</span></div>
          <strong>{{ uniqueCaregiverCount }} <small>位护理员</small></strong>
        </article>
        <article>
          <div><UiIcon name="calendar" /><span>出生日期</span></div>
          <strong class="date-value">{{ resident.birthDate || '未登记' }}</strong>
        </article>
      </div>
      <div v-if="tab !== 'history'" class="profile-columns">
        <section :key="tab" class="panel information tab-content-enter">
          <div class="panel-head">
            <h2>{{ tab === 'profile' ? '基本信息' : '紧急联系人' }}</h2>
            <UiIcon :name="tab === 'profile' ? 'user' : 'phone'" />
          </div>
          <dl v-if="tab === 'profile'">
            <div>
              <dt>档案编号</dt>
              <dd>{{ resident.residentNo }}</dd>
            </div>
            <div>
              <dt>证件号码</dt>
              <dd>{{ resident.idCardMasked || '未登记' }}</dd>
            </div>
            <div>
              <dt>联系电话</dt>
              <dd>{{ resident.phone || '未登记' }}</dd>
            </div>
            <div>
              <dt>联系人</dt>
              <dd>
                {{ resident.contactName || '未登记'
                }}<span v-if="resident.contactRelation" class="muted"> · {{ resident.contactRelation }}</span>
              </dd>
            </div>
            <div>
              <dt>联系人电话</dt>
              <dd>{{ resident.contactPhone || '未登记' }}</dd>
            </div>
          </dl>
          <dl v-else>
            <div>
              <dt>联系人姓名</dt>
              <dd>{{ resident.contactName || '未登记' }}</dd>
            </div>
            <div>
              <dt>与老人关系</dt>
              <dd>{{ resident.contactRelation || '未登记' }}</dd>
            </div>
            <div>
              <dt>联系电话</dt>
              <dd>{{ resident.contactPhone || '未登记' }}</dd>
            </div>
          </dl>
          <div class="notes-section">
            <h3>健康备注</h3>
            <p>{{ resident.healthNotes || '暂未记录健康备注。' }}</p>
          </div>
        </section>
        <div class="profile-side">
          <section class="panel team-panel">
            <div class="panel-head">
              <h2>照护团队</h2>
              <button v-if="canManageAssignments" class="btn small" @click="openAssign">
                <UiIcon name="plus" /> 分配
              </button>
            </div>
            <p v-if="resident.caregivers.length > uniqueCaregiverCount" class="team-note">
              {{ uniqueCaregiverCount }} 位护理员，共
              {{ resident.caregivers.length }} 条生效分配记录；存在重复分配，以下保留完整记录。
            </p>
            <div v-if="!resident.caregivers.length" class="empty-state">尚未分配护理员</div>
            <div
              v-for="(person, index) in resident.caregivers"
              :key="`${person.caregiverId}:${index}`"
              class="team-person"
            >
              <span class="avatar">{{ person.caregiverName.slice(-2) }}</span>
              <div>
                <strong>{{ person.caregiverName }}</strong>
                <p class="muted">{{ person.startDate }} 起负责照护</p>
              </div>
              <UiIcon name="check-circle" />
            </div>
          </section>
          <section class="panel allergy-panel">
            <span class="allergy-icon"><UiIcon name="shield" /></span>
            <h2>过敏与注意事项</h2>
            <p>{{ resident.allergyNotes || '尚未登记过敏信息，请在照护前核实。' }}</p>
          </section>
        </div>
      </div>
      <section v-else class="panel admission-panel tab-content-enter">
        <div class="panel-head">
          <div>
            <h2>入住记录</h2>
            <p class="muted">查看入住、床位与退住时间</p>
          </div>
          <button class="btn small" @click="loadAdmissions()">刷新记录</button>
        </div>
        <div v-if="admissionsError" class="error-state">
          {{ admissionsError }} <button class="btn small" @click="loadAdmissions()">重试</button>
        </div>
        <div v-else-if="admissionsLoading" class="empty-state" role="status" aria-busy="true">正在加载入住记录…</div>
        <div v-else-if="!admissions.length" class="empty-state">暂无入住记录</div>
        <div v-else class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>床位</th>
                <th>入住时间</th>
                <th>退住时间</th>
                <th>状态</th>
                <th>备注</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="admission in admissions" :key="admission.id">
                <td>{{ admission.bedLabel || '—' }}</td>
                <td>{{ formatDateTime(admission.admitAt) }}</td>
                <td>{{ formatDateTime(admission.dischargeAt) }}</td>
                <td>
                  <span class="badge">{{ admission.status === 'ACTIVE' ? '在住' : '已退住' }}</span>
                </td>
                <td>{{ admission.note || '—' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
      <ResidentFormModal v-model="editing" :resident="resident" @saved="saved" />
      <UiModal
        :model-value="assignVisible"
        title="分配护理员"
        width="520px"
        :busy="assigning"
        @update:model-value="closeAssign"
        ><form class="assignment-form" @submit.prevent="assignCaregiver">
          <p class="muted">为 {{ resident.name }} 添加负责照护的护理员。</p>
          <div v-if="caregiversError || assignmentError" class="error-state" role="alert">
            {{ caregiversError || assignmentError }}
            <button v-if="caregiversError" type="button" class="btn small" @click="load">重试</button>
          </div>
          <label class="field"
            >护理员<select v-model="selectedCaregiver" :disabled="caregiversLoading || assigning" required>
              <option :value="null">{{ caregiversLoading ? '加载中…' : '请选择护理员' }}</option>
              <option v-for="person in caregivers" :key="person.id" :value="person.id">
                {{ person.displayName }} · {{ person.username }}
              </option>
            </select></label
          >
          <p v-if="!caregiversLoading && !caregivers.length" class="muted">暂无可分配的护理员。</p>
          <div class="form-actions">
            <button type="button" class="btn" :disabled="assigning" @click="closeAssign">取消</button
            ><button class="btn primary" :disabled="assigning || !selectedCaregiver">
              {{ assigning ? '正在分配…' : '确认分配' }}
            </button>
          </div>
        </form></UiModal
      >
    </template>
  </div>
</template>
<style scoped>
.tab-content-enter {
  animation: ui-page-in var(--ui-motion-base) var(--ui-ease-out);
}
.detail-breadcrumb {
  display: flex;
  gap: 14px;
  font-size: 13px;
  align-items: center;
  color: var(--ui-muted);
}
.detail-breadcrumb a {
  color: inherit;
  text-decoration: none;
}
.profile-banner {
  display: flex;
  align-items: center;
  gap: 16px;
  background: linear-gradient(110deg, white, var(--ui-cream));
  padding: 18px;
  border: 1px solid white;
  border-radius: 16px;
}
.profile-avatar {
  height: 56px;
  width: 56px;
  display: grid;
  place-items: center;
  background: var(--ui-mist);
  border: 3px solid white;
  border-radius: 50%;
  font-size: 23px;
  color: #315f98;
}
.profile-name h1 {
  margin: 0 0 6px;
  font-size: 24px;
}
.profile-name p {
  margin: 0;
  color: var(--ui-muted);
  font-size: 14px;
}
.profile-name p span {
  margin-left: 20px;
}
.profile-actions {
  margin-left: auto;
  display: flex;
  gap: 15px;
  align-items: center;
}
.profile-tabs {
  align-self: flex-start;
}
.profile-tabs span {
  margin-left: 6px;
  color: var(--ui-muted);
}
.profile-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}
.profile-metrics article {
  border-radius: 16px;
  padding: 16px;
  background: var(--ui-surface);
}
.profile-metrics article > div {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
  color: var(--ui-muted);
  margin-bottom: 12px;
}
.profile-metrics strong {
  font-size: 22px;
  font-weight: 700;
}
.profile-metrics small {
  font-size: 12px;
  font-weight: 400;
  color: var(--ui-muted);
}
.profile-metrics .bed-value,
.profile-metrics .date-value {
  font-size: 21px;
}
.profile-columns {
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(320px, 1fr);
  gap: 16px;
}
.information,
.team-panel,
.allergy-panel,
.admission-panel {
  padding: 18px;
}
.panel-head h2,
.allergy-panel h2 {
  font-size: 19px;
  margin: 0;
}
.panel-head {
  margin-bottom: 14px;
}
.information dl {
  margin: 12px 0 0;
}
.information dl > div {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 0;
  border-bottom: 1px dashed var(--ui-border);
  font-size: 14px;
}
.information dt {
  color: var(--ui-muted);
}
.information dd {
  margin: 0;
  text-align: right;
}
.notes-section {
  padding-top: 16px;
}
.notes-section h3 {
  font-size: 14px;
}
.notes-section p,
.allergy-panel p {
  font-size: 14px;
  line-height: 1.8;
  color: var(--ui-muted);
  white-space: pre-wrap;
}
.profile-side {
  display: grid;
  gap: 16px;
  align-content: start;
}
.team-note {
  font-size: 12px;
  color: var(--ui-muted);
  line-height: 1.7;
}
.team-person {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 12px 0;
  border-bottom: 1px solid var(--ui-border);
}
.team-person:last-child {
  border-bottom: 0;
}
.team-person > svg {
  margin-left: auto;
  color: var(--ui-blue);
}
.team-person strong {
  font-weight: 500;
  font-size: 15px;
}
.team-person p {
  font-size: 12px;
  margin: 7px 0 0;
}
.allergy-panel {
  background: var(--ui-cream);
}
.allergy-icon {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  background: white;
  border-radius: 50%;
  color: var(--ui-blue);
  margin-bottom: 14px;
}
.assignment-form {
  display: grid;
  gap: 16px;
}
.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
@media (max-width: 1000px) {
  .profile-metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .profile-columns {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 650px) {
  .profile-banner {
    flex-wrap: wrap;
    padding: 16px;
  }
  .profile-actions {
    width: 100%;
    margin-left: 0;
  }
  .profile-metrics article {
    padding: 18px;
  }
  .profile-name p span {
    display: block;
    margin: 8px 0 0;
  }
}
</style>
