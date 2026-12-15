<script setup lang="ts">
import { vSlidingSelection } from '@/ui/composables/interaction'
import { computed, reactive, ref } from 'vue'
import { useCarePlans, createBlankPlanItem } from '@/features/care-plans/composables/useCarePlans'
import { planStatus, careLevel } from '@/shared/constants/status'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiModal from '@/ui/components/UiModal.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
const c = reactive(useCarePlans())
const assignedCaregivers = computed(() => [
  ...new Map((c.selectedResidentInfo?.caregivers ?? []).map((person) => [person.caregiverId, person])).values()
])
const search = ref('')
const visibleResidents = computed(() =>
  c.residents.filter((r) => `${r.name} ${r.residentNo}`.toLowerCase().includes(search.value.trim().toLowerCase()))
)
const pickerOpen = ref(false)
function openResidentPicker() {
  search.value = ''
  pickerOpen.value = true
}
function selectResident(id: number) {
  statusFilter.value = ''
  c.selectedResident = id
  pickerOpen.value = false
}
const statusFilter = ref('')
const filters = computed(() => [
  { value: '', label: '全部计划', count: c.plans.length },
  { value: 'ACTIVE', label: '已发布', count: c.plans.filter((plan) => plan.status === 'ACTIVE').length },
  { value: 'DRAFT', label: '草稿', count: c.plans.filter((plan) => plan.status === 'DRAFT').length },
  { value: 'ARCHIVED', label: '已归档', count: c.plans.filter((plan) => plan.status === 'ARCHIVED').length }
])
const visiblePlans = computed(() => c.plans.filter((p) => !statusFilter.value || p.status === statusFilter.value))
const planValidation = ref('')
function openCreate() {
  planValidation.value = ''
  c.openCreate()
}
async function create() {
  planValidation.value = ''
  if (c.form.endDate && c.form.endDate < c.form.startDate) {
    planValidation.value = '结束日期不能早于开始日期'
    return
  }
  if (c.form.items.some((item) => !item.careItemId || !item.frequency.trim() || !item.timeSlots.trim())) {
    planValidation.value = '请完整填写护理项目、频次与执行时间'
    return
  }
  await c.submitPlan()
}
</script>
<template>
  <div class="page-stack care-plans-page">
    <header class="page-heading">
      <h1>护理计划</h1>
      <button v-if="c.canManagePlans" class="btn primary" :disabled="!c.selectedResident" @click="openCreate">
        <UiIcon name="plus" />新建护理计划
      </button>
    </header>
    <section class="panel resident-context" aria-label="当前照护对象">
      <div class="resident-identity">
        <span class="avatar resident-avatar">{{ c.selectedResidentInfo?.name.slice(-2) || '—' }}</span>
        <div class="resident-name">
          <span class="context-label">照护对象</span>
          <div class="resident-name-line">
            <h2>{{ c.selectedResidentInfo?.name || (c.residentsLoading ? '正在加载…' : '请选择老人') }}</h2>
            <button
              class="switch-resident"
              aria-haspopup="dialog"
              :aria-expanded="pickerOpen"
              @click="openResidentPicker"
            >
              {{ c.selectedResidentInfo ? '切换老人' : '选择老人' }}<UiIcon name="chevron-down" :size="15" />
            </button>
          </div>
          <span v-if="c.selectedResidentInfo" class="resident-number">{{ c.selectedResidentInfo.residentNo }}</span>
        </div>
      </div>
      <template v-if="c.selectedResidentInfo">
        <div class="context-field">
          <span class="context-label">护理等级</span
          ><UiStatus :value="c.selectedResidentInfo.careLevel || ''" :map="careLevel" />
        </div>
        <div class="context-field care-team">
          <span class="context-label">负责护理员</span
          ><strong>{{ assignedCaregivers.map((person) => person.caregiverName).join('、') || '暂未分配' }}</strong>
        </div>
        <RouterLink :to="`/residents/${c.selectedResident}`" class="btn small record-link" aria-label="查看老人档案"
          >查看档案<UiIcon name="arrow-up-right" :size="16"
        /></RouterLink>
      </template>
    </section>
    <div v-if="c.residentsError" class="error-state" role="alert">
      {{ c.residentsError }}<button class="btn small" @click="c.loadResidents">重试</button>
    </div>
    <section class="plans-main" aria-label="护理计划列表" :aria-busy="c.loading || c.residentsLoading">
      <div class="plan-toolbar">
        <nav v-sliding-selection class="plan-tabs" aria-label="计划状态">
          <button
            v-for="filter in filters"
            :key="filter.value"
            :class="{ active: statusFilter === filter.value }"
            :aria-pressed="statusFilter === filter.value"
            @click="statusFilter = filter.value"
          >
            {{ filter.label }}<span>{{ c.loading || c.planError ? '—' : filter.count }}</span>
          </button>
        </nav>
        <button
          class="btn icon-btn"
          :disabled="c.loading || !c.selectedResident"
          aria-label="刷新护理计划"
          @click="c.loadPlans"
        >
          <UiIcon name="refresh" :size="18" />
        </button>
      </div>
      <div v-if="c.planError || c.publishError" class="error-state" role="alert">
        {{ c.planError || c.publishError }}<button class="btn small" @click="c.loadPlans">重试</button>
      </div>
      <div v-if="c.loading || c.residentsLoading" class="panel empty-state" role="status" aria-busy="true">
        正在加载照护计划…
      </div>
      <div v-else-if="!c.planError && !c.residentsError && !visiblePlans.length" class="panel empty-state plan-empty">
        <span class="empty-symbol"><UiIcon name="clipboard" :size="30" /></span>
        <h3>{{ !c.selectedResident ? '选择一位老人开始' : statusFilter ? '暂无该状态的计划' : '还没有护理计划' }}</h3>
        <p>
          {{
            !c.selectedResident
              ? '从上方选择照护对象，查看个人护理安排。'
              : statusFilter
                ? '可以切换状态，查看其他计划。'
                : '制定护理项目与执行时间，发布后即可生成护理任务。'
          }}
        </p>
        <button v-if="statusFilter" class="btn" @click="statusFilter = ''">查看全部计划</button>
        <button v-else-if="c.canManagePlans && c.selectedResident" class="btn primary" @click="openCreate">
          新建护理计划
        </button>
        <button v-else-if="!c.selectedResident" class="btn" @click="openResidentPicker">选择老人</button>
      </div>
      <article
        v-for="plan in visiblePlans"
        :key="plan.id"
        class="panel plan-card"
        :class="{ current: plan.status === 'ACTIVE' }"
      >
        <div class="plan-overview">
          <div class="plan-version">
            <span class="plan-symbol"><UiIcon name="clipboard" :size="20" /></span
            ><UiStatus :value="plan.status" :map="planStatus" />
          </div>
          <h2>
            护理计划 <span>V{{ plan.versionNo }}</span>
          </h2>
          <dl class="plan-dates">
            <div>
              <dt>开始日期</dt>
              <dd>{{ plan.startDate }}</dd>
            </div>
            <div>
              <dt>结束日期</dt>
              <dd>{{ plan.endDate || '长期照护' }}</dd>
            </div>
          </dl>
          <div class="plan-actions">
            <button
              v-if="c.canManagePlans && plan.status === 'DRAFT'"
              class="btn primary"
              :disabled="c.publishingPlanId !== null"
              @click="c.publish(plan)"
            >
              {{ c.publishingPlanId === plan.id ? '发布中…' : '发布计划' }}<UiIcon name="arrow-right" :size="17" />
            </button>
            <button
              v-if="c.canGenerateTasks && plan.status === 'ACTIVE'"
              class="btn primary"
              @click="c.openGenerate(plan)"
            >
              生成护理任务<UiIcon name="arrow-right" :size="17" />
            </button>
            <span v-if="plan.status === 'ARCHIVED'" class="archived-note"
              ><UiIcon name="history" :size="15" />历史版本，仅供查看</span
            >
          </div>
        </div>
        <div class="plan-detail">
          <header class="plan-detail-heading">
            <h3>护理项目</h3>
            <span>{{ plan.items.length }} 项安排</span>
          </header>
          <div v-if="plan.items.length" class="items-table-wrap">
            <table class="items-table">
              <thead>
                <tr>
                  <th scope="col">项目 / 频次</th>
                  <th scope="col">执行时间</th>
                  <th scope="col">负责护理员</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="(item, index) in plan.items" :key="item.id || index">
                  <td>
                    <div class="item-description">
                      <span class="item-number">{{ String(index + 1).padStart(2, '0') }}</span>
                      <div>
                        <strong>{{ item.careItemName || `护理项目 ${item.careItemId}` }}</strong><span>{{
                          item.frequency
                        }}</span>
                      </div>
                    </div>
                  </td>
                  <td>
                    <div class="item-times">
                      <span
                        v-for="(time, timeIndex) in item.timeSlots
                          .split(',')
                          .map((value) => value.trim())
                          .filter(Boolean)"
                        :key="timeIndex"
                        ><UiIcon name="clock" :size="14" />{{ time }}</span
                      >
                    </div>
                  </td>
                  <td>
                    <span class="item-assignee"
                      ><UiIcon name="user" :size="15" />{{
                        item.assigneeName || (item.assigneeId ? `护理员 ${item.assigneeId}` : '待指定')
                      }}</span
                    >
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="no-items">此计划暂无护理项目。</p>
          <div v-if="plan.note" class="plan-note">
            <UiIcon name="info" :size="16" />
            <div>
              <strong>计划备注</strong>
              <p>{{ plan.note }}</p>
            </div>
          </div>
        </div>
      </article>
    </section>
    <UiModal v-model="pickerOpen" title="选择照护对象" width="760px">
      <div class="resident-picker">
        <label class="picker-search"
          ><UiIcon name="search" :size="18" /><input
            v-model="search"
            aria-label="搜索老人"
            placeholder="搜索姓名或档案号"
            autofocus
        /></label>
        <p class="picker-scope">在册老人 · 最多显示 100 位 · 当前加载 {{ c.residents.length }} 位</p>
        <div v-if="c.residentsError" class="error-state" role="alert">
          {{ c.residentsError }}<button class="btn small" @click="c.loadResidents">重试</button>
        </div>
        <div v-else-if="c.residentsLoading" class="empty-state" role="status">加载中…</div>
        <div v-else-if="!visibleResidents.length" class="empty-state" role="status">暂无匹配的老人</div>
        <div v-else class="resident-options">
          <button
            v-for="resident in visibleResidents"
            :key="resident.id"
            :aria-label="`选择${resident.name}`"
            :aria-pressed="resident.id === c.selectedResident"
            :class="{ selected: resident.id === c.selectedResident }"
            @click="selectResident(resident.id)"
          >
            <span class="avatar">{{ resident.name.slice(-2) }}</span><span class="resident-option-copy"
              ><strong>{{ resident.name }}</strong
              ><small>{{ resident.residentNo }}</small></span
            ><UiIcon v-if="resident.id === c.selectedResident" name="check-circle" :size="18" />
          </button>
        </div>
      </div>
    </UiModal>
    <UiModal
      :model-value="c.createVisible"
      title="制定护理计划"
      width="860px"
      :busy="c.saving"
      @update:model-value="c.closeCreate"
      ><form class="plan-form" @submit.prevent="create">
        <div class="form-person">
          <span class="avatar">{{ c.selectedResidentInfo?.name.slice(-2) }}</span>
          <div>
            <strong>{{ c.selectedResidentInfo?.name }}</strong>
            <p>先保存草稿，确认后发布执行。</p>
          </div>
        </div>
        <div v-if="c.createError || planValidation" class="error-state" role="alert">
          {{ c.createError || planValidation }}
        </div>
        <div class="form-grid">
          <label class="field">开始日期<input v-model="c.form.startDate" type="date" required /></label
          ><label class="field"
            >结束日期<input v-model="c.form.endDate" type="date" :min="c.form.startDate" /><small class="muted"
              >留空表示长期执行</small
            ></label
          >
        </div>
        <div class="items-heading">
          <h3>护理项目</h3>
          <button
            type="button"
            class="btn small"
            @click="c.form.items.push(createBlankPlanItem(c.careItems[0]?.id || 0))"
          >
            <UiIcon name="plus" />添加项目
          </button>
        </div>
        <div v-if="!c.careItems.length" class="error-state">当前没有可用的护理项目，请刷新页面重试或联系管理员。</div>
        <section v-for="(item, index) in c.form.items" :key="index" class="draft-item">
          <header>
            <span>项目 {{ String(index + 1).padStart(2, '0') }}</span
            ><button type="button" class="btn small" @click="c.form.items.splice(index, 1)">移除</button>
          </header>
          <div class="form-grid">
            <label class="field"
              >护理项目<select v-model="item.careItemId" required>
                <option :value="0" disabled>请选择</option>
                <option v-for="careItem in c.careItems" :key="careItem.id" :value="careItem.id">
                  {{ careItem.name }}
                </option>
              </select></label
            ><label class="field"
              >执行频次<input v-model="item.frequency" required placeholder="例如：每日两次" /></label
            ><label class="field"
              >执行时间<input
                v-model="item.timeSlots"
                required
                pattern="([01][0-9]|2[0-3]):[0-5][0-9](,([01][0-9]|2[0-3]):[0-5][0-9])*"
                placeholder="08:00,20:00"
              /><small class="muted">多个时间用英文逗号分隔</small></label
            ><label class="field"
              >负责护理员<select v-model="item.assigneeId">
                <option :value="null">暂不指定</option>
                <option
                  v-for="caregiver in assignedCaregivers"
                  :key="caregiver.caregiverId"
                  :value="caregiver.caregiverId"
                >
                  {{ caregiver.caregiverName }}
                </option></select
              ><small class="muted">可选择已分配给该老人的护理员</small></label
            >
          </div>
        </section>
        <label class="field"
          >计划备注<textarea v-model="c.form.note" rows="3" placeholder="记录照护目标与执行注意事项" />
        </label>
        <footer class="actions form-footer">
          <button type="button" class="btn" :disabled="c.saving" @click="c.closeCreate">取消</button
          ><button class="btn primary" :disabled="c.saving || !c.careItems.length">
            {{ c.saving ? '保存中…' : '保存为草稿' }}
          </button>
        </footer>
      </form></UiModal
    >
    <UiModal
      :model-value="c.generateVisible"
      title="生成护理任务"
      width="680px"
      :busy="c.generating"
      @update:model-value="c.closeGenerate"
      ><form class="plan-form" @submit.prevent="c.doGenerate">
        <p class="muted">为 {{ c.selectedResidentInfo?.name }} 生成所选日期内的护理任务；已有任务不会重复创建。</p>
        <div class="form-grid">
          <label class="field">从<input v-model="c.generateForm.fromDate" type="date" required /></label
          ><label class="field"
            >至<input v-model="c.generateForm.toDate" type="date" :min="c.generateForm.fromDate" required
          /></label>
        </div>
        <div v-if="c.generateError" class="error-state">{{ c.generateError }}</div>
        <section v-if="c.batchResult" class="batch-result">
          <div class="batch-summary">
            <span
              ><strong>{{ c.batchResult.totalCreated }}</strong
              >新建任务</span
            ><span
              ><strong>{{ c.batchResult.totalExisting }}</strong
              >已存在</span
            ><span
              ><strong>{{ c.batchResult.totalFailed }}</strong
              >失败</span
            >
          </div>
          <div v-for="result in c.batchResult.results" :key="result.residentId" class="batch-person">
            <strong>{{ result.residentName }}</strong>
            <p>新建 {{ result.created }} · 已存在 {{ result.existing }} · 失败 {{ result.failed }}</p>
            <p v-if="result.message" :class="{ 'error-text': result.failed }">{{ result.message }}</p>
            <small v-if="result.errorCode">{{ result.errorCode }}</small>
          </div>
        </section>
        <footer class="actions form-footer">
          <button type="button" class="btn" :disabled="c.generating" @click="c.closeGenerate">
            {{ c.batchResult ? '完成' : '取消' }}</button><button class="btn primary" :disabled="c.generating">
            {{ c.generating ? '正在生成…' : c.batchResult ? '再次生成' : '确认生成任务' }}
          </button>
        </footer>
      </form></UiModal
    >
  </div>
</template>
<style scoped>
.care-plans-page {
  width: 100%;
  max-width: 1360px;
  margin-inline: auto;
  gap: 22px;
}
.resident-context {
  display: grid;
  grid-template-columns: minmax(280px, 1.3fr) minmax(110px, 0.5fr) minmax(150px, 1fr) auto;
  align-items: center;
  gap: 24px;
  padding: 22px 26px;
  border: 1px solid var(--ui-border);
  background: linear-gradient(100deg, #edf6fc 0%, #fff 60%);
}
.resident-identity {
  display: flex;
  align-items: center;
  gap: 16px;
  min-width: 0;
}
.resident-avatar {
  width: 58px;
  height: 58px;
  background: #d8eaf7;
  color: var(--ui-blue);
  font-size: 17px;
  font-weight: 700;
  border: 3px solid white;
}
.resident-name {
  min-width: 0;
  display: grid;
  gap: 5px;
}
.context-label,
.resident-number {
  font-size: 12px;
  color: var(--ui-muted);
}
.resident-name-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}
.resident-name h2 {
  font-size: 22px;
  overflow-wrap: anywhere;
}
.switch-resident {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 7px 9px;
  border: 1px solid #b8d2e7;
  border-radius: 8px;
  background: #fff;
  color: var(--ui-blue);
  font-size: 12px;
  font-weight: 600;
}
.switch-resident:hover {
  background: #eaf3fb;
}
.context-field {
  min-width: 0;
  display: flex;
  align-items: flex-start;
  flex-direction: column;
  gap: 10px;
  padding-left: 24px;
  border-left: 1px solid var(--ui-border);
}
.context-field strong {
  font-size: 14px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}
.plans-main {
  display: grid;
  gap: 18px;
  min-width: 0;
}
.plan-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}
.plan-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.plan-tabs button {
  display: flex;
  align-items: center;
  gap: 9px;
  border: 1px solid transparent;
  background: transparent;
  border-radius: 10px;
  padding: 10px 13px;
  font-size: 13px;
  color: var(--ui-ink);
  min-height: 42px;
}
.plan-tabs button span {
  display: inline-grid;
  place-items: center;
  min-width: 22px;
  height: 22px;
  padding: 0 5px;
  background: #e8eef2;
  border-radius: 6px;
  font-size: 12px;
}
.plan-tabs button:hover {
  background: #eaf2f7;
}
.plan-tabs button.active {
  color: var(--ui-blue);
  background: #fff;
  border-color: #d4e3ef;
  font-weight: 700;
}
.plan-tabs button.active span {
  color: #fff;
  background: var(--ui-blue);
}
.plan-card {
  display: grid;
  grid-template-columns: 248px minmax(0, 1fr);
  padding: 0;
  border: 1px solid var(--ui-border);
  overflow: hidden;
}
.plan-card.current {
  border-color: #c1d9eb;
}
.plan-overview {
  padding: 24px;
  background: #f7f9fa;
  border-right: 1px solid var(--ui-border);
  display: flex;
  flex-direction: column;
  gap: 18px;
}
.current .plan-overview {
  background: linear-gradient(150deg, #e8f3fc, #f3f8fc);
}
.plan-version {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.plan-symbol {
  width: 36px;
  height: 36px;
  border: 1px solid #d3e3ef;
  border-radius: 10px;
  background: white;
  display: grid;
  place-items: center;
  color: var(--ui-blue);
}
.plan-overview h2 {
  font-size: 20px;
}
.plan-overview h2 span {
  font-size: 14px;
  margin-left: 5px;
}
.plan-dates {
  display: grid;
  gap: 12px;
  margin: 0;
  font-size: 13px;
}
.plan-dates > div {
  display: flex;
  justify-content: space-between;
  gap: 12px;
}
.plan-dates dd {
  margin: 0;
  font-weight: 500;
}
.plan-actions {
  margin-top: auto;
  padding-top: 6px;
}
.plan-actions:empty {
  display: none;
}
.plan-actions .btn {
  width: 100%;
  border-radius: 10px;
}
.archived-note {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
}
.plan-detail {
  padding: 24px;
  min-width: 0;
}
.plan-detail-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 20px;
}
.plan-detail-heading h3 {
  font-size: 17px;
}
.plan-detail-heading > span {
  font-size: 12px;
  padding: 4px 9px;
  background: var(--ui-soft);
  border-radius: 6px;
}
.items-table-wrap {
  overflow-x: auto;
}
.items-table {
  width: 100%;
  table-layout: fixed;
  border-collapse: collapse;
  min-width: 450px;
}
.items-table th {
  padding: 11px 14px;
  background: var(--ui-soft);
  font-size: 12px;
  font-weight: 600;
  text-align: left;
}
.items-table th:first-child {
  width: 43%;
  border-radius: 8px 0 0 8px;
}
.items-table th:nth-child(2) {
  width: 31%;
}
.items-table th:last-child {
  border-radius: 0 8px 8px 0;
}
.items-table td {
  padding: 21px 14px;
  vertical-align: top;
  border-bottom: 1px solid var(--ui-border);
  font-size: 13px;
  overflow-wrap: anywhere;
}
.item-description {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}
.item-number {
  font-size: 12px;
  line-height: 22px;
  font-variant-numeric: tabular-nums;
}
.item-description > div {
  display: grid;
  gap: 6px;
}
.item-description strong {
  font-size: 14px;
  line-height: 1.6;
}
.item-description > div > span {
  font-size: 12px;
}
.item-times {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
}
.item-times > span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 7px;
  color: var(--ui-blue);
  background: #edf5fb;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}
.item-assignee {
  display: flex;
  align-items: center;
  gap: 7px;
  padding-top: 5px;
  line-height: 1.5;
}
.plan-note {
  display: flex;
  gap: 10px;
  padding: 14px;
  border-radius: 10px;
  background: var(--ui-cream);
  margin-top: 20px;
  font-size: 13px;
  overflow-wrap: anywhere;
}
.plan-note > svg {
  margin-top: 3px;
}
.plan-note p {
  margin-top: 4px;
  white-space: pre-wrap;
}
.no-items {
  font-size: 13px;
  padding: 24px 0;
}
.plan-empty {
  padding: 45px 20px;
  border: 1px dashed #cbdce8;
}
.empty-symbol {
  display: grid;
  place-items: center;
  width: 60px;
  height: 60px;
  border-radius: 18px;
  color: var(--ui-blue);
  background: #e9f3fb;
}
.resident-picker {
  display: grid;
  gap: 14px;
}
.picker-search {
  display: flex;
  align-items: center;
  gap: 10px;
  border: 1px solid var(--ui-border);
  border-radius: 12px;
  padding: 0 14px;
  background: var(--ui-soft);
}
.picker-search:focus-within {
  border-color: var(--ui-blue);
}
.picker-search input {
  width: 100%;
  min-width: 0;
  border: 0;
  background: transparent;
  padding-inline: 0;
  box-shadow: none;
  font-size: 14px;
}
.picker-scope {
  font-size: 12px;
}
.resident-options {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  max-height: min(430px, 52dvh);
  overflow-y: auto;
  padding: 4px;
}
.resident-options button {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px;
  min-width: 0;
  text-align: left;
  color: var(--ui-ink);
  border: 1px solid var(--ui-border);
  border-radius: 12px;
  background: white;
}
.resident-options button:hover {
  background: #f3f8fc;
  border-color: #b8d2e7;
}
.resident-options button.selected {
  border-color: #8eb9db;
  background: #eaf4fc;
}
.resident-options .avatar {
  width: 38px;
  height: 38px;
  font-size: 12px;
}
.resident-option-copy {
  display: grid;
  gap: 5px;
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
}
.resident-option-copy strong {
  font-size: 14px;
}
.resident-option-copy small {
  font-size: 12px;
}
.resident-options button > svg {
  color: var(--ui-blue);
}
.actions {
  display: flex;
  gap: 10px;
  align-items: center;
}
.plan-form {
  display: grid;
  gap: 16px;
}
.form-person {
  display: flex;
  align-items: center;
  gap: 15px;
}
.form-person p {
  font-size: 12px;
  color: var(--ui-muted);
  margin: 7px 0 0;
}
.items-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.items-heading h3 {
  font-size: 16px;
  margin: 0;
}
.draft-item {
  padding: 16px;
  border: 1px solid var(--ui-border);
  background: var(--ui-cream);
  border-radius: 14px;
}
.draft-item header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 17px;
  font-size: 12px;
  color: var(--ui-muted);
}
.form-footer {
  justify-content: flex-end;
  border-top: 1px solid var(--ui-border);
  padding-top: 16px;
}
.batch-result {
  border: 1px solid var(--ui-border);
  border-radius: 14px;
  padding: 16px;
}
.batch-summary {
  display: flex;
  justify-content: space-around;
  border-bottom: 1px solid var(--ui-border);
  padding-bottom: 14px;
}
.batch-summary > span {
  display: grid;
  gap: 8px;
  font-size: 12px;
  color: var(--ui-muted);
}
.batch-summary strong {
  font-size: 28px;
  color: var(--ui-blue);
  font-weight: 700;
}
.batch-person {
  padding-top: 14px;
  font-size: 13px;
}
.batch-person p {
  color: var(--ui-muted);
  line-height: 1.6;
}
.batch-person .error-text {
  color: var(--ui-danger);
}
@media (max-width: 1180px) {
  .resident-context {
    grid-template-columns: minmax(240px, 1fr) auto;
    gap: 20px;
  }
  .resident-identity {
    grid-column: 1;
    grid-row: 1;
  }
  .record-link {
    grid-column: 2;
    grid-row: 1;
    justify-self: end;
  }
  .context-field {
    grid-row: 2;
    padding-left: 0;
    border: 0;
    flex-direction: row;
    align-items: center;
  }
  .care-team {
    justify-content: flex-end;
  }
  .plan-card {
    grid-template-columns: 218px minmax(0, 1fr);
  }
  .plan-overview,
  .plan-detail {
    padding: 20px;
  }
}
@media (max-width: 900px) {
  .plan-card {
    grid-template-columns: 1fr;
  }
  .plan-overview {
    display: grid;
    grid-template-columns: 1fr auto;
    align-items: center;
    gap: 14px 20px;
    border-right: 0;
    border-bottom: 1px solid var(--ui-border);
  }
  .plan-version {
    grid-column: 2;
    grid-row: 1;
  }
  .plan-symbol {
    display: none;
  }
  .plan-overview h2 {
    grid-column: 1;
    grid-row: 1;
  }
  .plan-dates {
    max-width: 250px;
  }
  .plan-actions {
    margin-top: 0;
    padding: 0;
  }
}
@media (max-width: 600px) {
  .care-plans-page {
    gap: 16px;
  }
  .page-heading {
    gap: 8px;
  }
  .page-heading .btn {
    padding-inline: 12px;
    font-size: 12px;
  }
  .resident-context {
    padding: 18px;
    grid-template-columns: minmax(0, 1fr) auto;
    gap: 16px 10px;
  }
  .resident-identity {
    grid-column: 1 / -1;
  }
  .resident-avatar {
    width: 48px;
    height: 48px;
    font-size: 14px;
  }
  .resident-name h2 {
    font-size: 20px;
  }
  .context-field {
    grid-column: 1;
    grid-row: auto;
    gap: 12px;
  }
  .care-team {
    grid-column: 1 / -1;
    justify-content: flex-start;
  }
  .record-link {
    grid-column: 2;
    grid-row: 2;
  }
  .plan-toolbar {
    gap: 8px;
    align-items: flex-start;
  }
  .plan-tabs {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    flex: 1;
    gap: 6px;
  }
  .plan-tabs button {
    justify-content: space-between;
    padding: 8px 10px;
    font-size: 12px;
  }
  .plan-overview,
  .plan-detail {
    padding: 18px;
  }
  .plan-dates {
    grid-column: 1 / -1;
    max-width: none;
  }
  .plan-actions {
    grid-column: 1 / -1;
  }
  .items-table {
    min-width: 0;
  }
  .items-table thead {
    display: none;
  }
  .items-table tbody,
  .items-table tr,
  .items-table td {
    display: block;
    width: 100%;
  }
  .items-table tr {
    border: 1px solid var(--ui-border);
    border-radius: 10px;
    padding: 14px;
    margin-bottom: 10px;
  }
  .items-table td {
    border: 0;
    padding: 0;
  }
  .items-table td + td {
    padding-top: 14px;
  }
  .item-assignee::before {
    content: '负责护理员';
    font-size: 12px;
  }
  .plan-detail-heading {
    margin-bottom: 14px;
  }
  .resident-options {
    grid-template-columns: 1fr;
  }
}
</style>
