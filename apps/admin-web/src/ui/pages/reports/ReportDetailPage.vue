<script setup lang="ts">
import { prefersReducedMotion, vSlidingSelection } from '@/ui/composables/interaction'
import { computed, ref, watch } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { useReportDetail, type ReportVersion } from '@/features/reports/composables/useReportDetail'
import type { ReviewDecision } from '@/features/reports/api/reports'
import { executionStatus, reviewStatus, reviewDecision } from '@/shared/constants/status'
import { formatDateTime } from '@/shared/types'
import UiIcon from '@/ui/components/UiIcon.vue'
import UiStatus from '@/ui/components/UiStatus.vue'
import UiModal from '@/ui/components/UiModal.vue'
import ReportInputPanel from './components/ReportInputPanel.vue'
const props = defineProps<{ reportId: number }>(),
  auth = useAuthStore()
const {
  report,
  evidence,
  evidenceLoading,
  evidenceError,
  initialLoading,
  refreshing,
  detailError,
  refreshError,
  actionError,
  actionNotice,
  reviewError,
  saving,
  submitting,
  reviewing,
  inputEditable,
  needsNewRevision,
  retryFailed,
  isAnalyzing,
  busy,
  canSubmit,
  manualText,
  metrics,
  uploaded,
  uploading,
  uploadError,
  uploadNotice,
  upload,
  load,
  saveDraft,
  submit,
  review
} = useReportDetail(() => props.reportId)
const editable = computed(() => auth.can('report:create') && (inputEditable.value || needsNewRevision.value))
const reviewOpen = ref(false),
  decision = ref<ReviewDecision>('CONFIRMED'),
  comment = ref(''),
  validation = ref('')
const expected = ref<ReportVersion>({ revision: 0, attempt: 0, resultVersion: 0, version: 0 })
const methods: Record<string, string> = {
  OCR: '图像识别',
  TEXT_LAYER: '文字层',
  PLAIN: '纯文本',
  MIXED: '混合提取',
  UNREADABLE: '无法读取'
}
const section = ref('input')
const reviewLabels: Record<ReviewDecision, string> = {
  CONFIRMED: '确认当前结果',
  REJECTED: '提交驳回结论',
  NEEDS_MORE_INPUT: '提交补充要求'
}
function openReview(value: ReviewDecision) {
  if (!report.value || !auth.can('report:review')) return
  decision.value = value
  comment.value = ''
  validation.value = ''
  reviewError.value = ''
  expected.value = {
    revision: report.value.currentRevision,
    attempt: report.value.currentAttempt,
    resultVersion: report.value.currentResultVersion,
    version: report.value.version ?? 0
  }
  reviewOpen.value = true
}
async function confirmReview() {
  if (decision.value !== 'CONFIRMED' && !comment.value.trim()) {
    validation.value = decision.value === 'NEEDS_MORE_INPUT' ? '请说明需要补充的资料' : '请填写驳回原因'
    return
  }
  validation.value = ''
  const result = await review(decision.value, comment.value.trim() || undefined, expected.value)
  if (result === 'success' || result === 'conflict') reviewOpen.value = false
}
function goToSection(value: string) {
  section.value = value
  const target = document.getElementById('report-' + value)
  target?.scrollIntoView?.({ behavior: prefersReducedMotion() ? 'auto' : 'smooth', block: 'start' })
  target?.focus({ preventScroll: true })
}
watch(
  () => props.reportId,
  () => {
    reviewOpen.value = false
  }
)
</script>
<template>
  <div class="page-stack">
    <div class="report-breadcrumb">
      <RouterLink to="/reports">体检报告</RouterLink><UiIcon name="chevron-right" :size="14" /><span>报告详情</span>
    </div>
    <div v-if="initialLoading" class="panel empty-state detail-loading" role="status" aria-busy="true">
      正在加载报告资料…
    </div>
    <section v-else-if="detailError" class="panel empty-state detail-load-state">
      <UiIcon name="file" :size="40" />
      <h2 id="detail-error-title">{{ detailError.status === 404 ? '报告不存在或已被移除' : '报告加载失败' }}</h2>
      <p>{{ detailError.message }}</p>
      <button class="btn primary" @click="load">重新加载</button>
    </section>
    <template v-else-if="report">
      <header class="report-overview panel">
        <div class="avatar report-avatar">{{ report.residentName?.slice(-2) || '护' }}</div>
        <div class="overview-heading">
          <RouterLink class="resident-name" :to="`/residents/${report.residentId}`">{{
            report.residentName || `老人 #${report.residentId}`
          }}</RouterLink>
          <h1>{{ report.title }}</h1>
          <p>第 {{ report.currentRevision }} 版输入 <span>·</span>提交时间 {{ formatDateTime(report.submittedAt) }}</p>
        </div>
        <button class="btn" :disabled="refreshing" @click="load">
          <UiIcon name="refresh" :size="17" />{{ refreshing ? '更新中…' : '刷新' }}
        </button>
      </header>
      <div v-if="refreshError || actionError" class="error-state ui-error" role="alert">
        {{ actionError || refreshError }}
      </div>
      <div v-if="actionNotice" class="action-notice" role="status">
        <UiIcon name="check-circle" :size="18" />{{ actionNotice }}
      </div>
      <nav v-sliding-selection class="tabs report-tabs" aria-label="报告内容">
        <button
          :aria-pressed="section === 'input'"
          :class="{ active: section === 'input' }"
          @click="goToSection('input')"
        >
          报告资料</button
        ><button
          :aria-pressed="section === 'result'"
          :class="{ active: section === 'result' }"
          @click="goToSection('result')"
        >
          分析结果</button
        ><button
          :aria-pressed="section === 'reviews'"
          :class="{ active: section === 'reviews' }"
          @click="goToSection('reviews')"
        >
          审核记录 <span>{{ report.reviews.length }}</span>
        </button>
      </nav>
      <div class="report-columns">
        <div class="report-main">
          <div v-if="needsNewRevision" class="revision-notice">
            <UiIcon name="info" />
            <div>
              <strong>{{
                report.reviewStatus === 'NEEDS_MORE_INPUT' ? '主管要求补充资料' : 'AI 需要更清晰的输入资料'
              }}</strong>
              <p>补充内容将保存为新的输入版本，已提交资料仍可查看。</p>
            </div>
          </div>
          <ReportInputPanel
            id="report-input"
            tabindex="-1"
            v-model:manualText="manualText"
            v-model:metrics="metrics"
            v-model:files="uploaded"
            :editable="editable"
            :uploading="uploading"
            :uploadError="uploadError"
            :uploadNotice="uploadNotice"
            :persisted="report.currentInput"
            :archived="needsNewRevision"
            :revision="report.currentRevision"
            @upload="upload"
          />
          <div
            v-if="auth.can('report:create') && (inputEditable || needsNewRevision || retryFailed)"
            class="report-submit"
          >
            <span class="muted">{{
              retryFailed ? '将使用当前已提交资料重新分析。' : '请核对报告资料，再提交分析。'
            }}</span>
            <div>
              <button v-if="inputEditable" class="btn" :disabled="busy" @click="saveDraft">
                {{ saving ? '保存中…' : '保存草稿' }}</button><button
                class="btn primary"
                :disabled="!canSubmit"
                @click="submit"
              >
                {{
                  submitting
                    ? '提交中…'
                    : needsNewRevision
                      ? '保存为新版本并提交'
                      : retryFailed
                        ? `重新提交第 ${report.currentRevision} 版输入`
                        : '提交 AI 分析'
                }}<UiIcon name="arrow-up-right" :size="17" />
              </button>
            </div>
          </div>
          <section id="report-reviews" tabindex="-1" class="panel reviews-panel">
            <div class="panel-head">
              <div>
                <h2>人工审核记录</h2>
              </div>
              <span class="badge">{{ report.reviews.length }} 条</span>
            </div>
            <p v-if="!report.reviews.length" class="muted no-reviews">尚无审核记录。分析完成后由护理主管核对确认。</p>
            <article v-for="(item, index) in report.reviews" :key="index" class="review-record">
              <div class="review-record-head">
                <span class="avatar">{{ item.reviewerName?.slice(-2) || '审' }}</span>
                <div>
                  <strong>{{ item.reviewerName }}</strong><small>{{ formatDateTime(item.createdAt) }}</small>
                </div>
                <UiStatus :value="item.decision" :map="reviewDecision" />
              </div>
              <p v-if="item.comment">{{ item.comment }}</p>
              <span class="muted review-meta"
                >输入 r{{ item.inputRevision }} · 分析 a{{ item.attempt }} · 结果 v{{ item.resultVersion }}</span
              >
            </article>
          </section>
        </div>
        <aside class="report-aside">
          <section id="report-result" tabindex="-1" class="panel report-result">
            <div class="result-heading">
              <span class="result-icon"><UiIcon name="sparkles" :size="23" /></span>
              <div>
                <h2>辅助分析结果</h2>
              </div>
            </div>
            <div class="status-row">
              <span>分析进度</span><UiStatus :value="report.executionStatus" :map="executionStatus" />
            </div>
            <div class="status-row">
              <span>人工审核</span><UiStatus :value="report.reviewStatus" :map="reviewStatus" />
            </div>
            <div v-if="isAnalyzing" class="analysis-progress">
              <span class="pulse-dot"></span><strong>正在处理报告资料</strong>
              <p>页面会自动更新分析进度，可以稍后返回查看。</p>
            </div>
            <template v-else-if="report.summary"
              ><div class="summary-text">{{ report.summary }}</div>
              <div class="source-note">
                <UiIcon name="file" :size="17" /><span
                  >分析依据：第 {{ report.currentRevision }} 版报告资料<br />分析 a{{ report.currentAttempt }} · 结果
                  v{{ report.currentResultVersion }}</span
                >
              </div></template
            >
            <div v-else class="empty-result">
              <UiIcon name="file" :size="32" />
              <p>
                {{
                  report.executionStatus === 'FAILED'
                    ? '本次分析未完成，可重新提交当前资料。'
                    : report.executionStatus === 'NEEDS_INPUT'
                      ? '请补充可读取的报告文字或指标。'
                      : '提交资料后，分析结果将在这里呈现。'
                }}
              </p>
            </div>
            <p v-if="evidenceLoading" class="muted">正在核对分析依据…</p>
            <p v-else-if="evidenceError" class="error-state" role="alert">
              {{ evidenceError }}<button class="btn small" :disabled="refreshing" @click="load">刷新</button>
            </p>
            <div v-else-if="evidence" class="evidence">
              <p v-for="(warning, index) in evidence.warnings" :key="'w' + index" class="warning">
                <strong>{{
                  warning.severity === 'BLOCKING' ? '资料不完整' : warning.severity === 'INFO' ? '提示' : '需复核'
                }}</strong>
                {{ warning.message || warning.code }} {{ warning.sourceRef }}
              </p>
              <p v-for="(reason, index) in evidence.needsInput" :key="'n' + index" class="warning">
                待补充 {{ reason }}
              </p>
              <h3 v-if="evidence.abnormalItems?.length">需关注的指标</h3>
              <article v-for="(item, index) in evidence.abnormalItems" :key="'i' + index">
                <b>{{ item.name }} {{ item.rawValue }} {{ item.unit }}</b>
                <p v-if="item.referenceText">参考范围 {{ item.referenceText }}</p>
                <p>{{ item.note }}</p>
              </article>
              <details v-for="source in evidence.sourceReferences" :key="source.fileId">
                <summary>
                  {{
                    report.currentInput.files.find((f) => String(f.fileId) === String(source.fileId))?.originalName ??
                    '附件 ' + source.fileId
                  }}
                  · {{ source.status === 'COMPLETE' ? '已完整提取' : '提取不完整' }}
                </summary>
                <p>{{ methods[source.method] ?? source.method }} · {{ source.charCount }} 字符</p>
                <p v-for="(pg, i) in source.pages" :key="i">
                  {{ pg.page ? '第 ' + pg.page + ' 页' : '图片' }} · {{ methods[pg.method] ?? pg.method }} ·
                  {{ pg.charCount }} 字符
                </p>
              </details>
              <details v-if="evidence.modelMetadata?.model">
                <summary>模型与解析版本</summary>
                <p>
                  {{ evidence.modelMetadata.model }} · {{ evidence.modelMetadata.promptVersion || '未登记' }} ·
                  {{ evidence.modelMetadata.parserVersion || '未登记' }}
                </p>
              </details>
              <p v-else-if="!evidence.sourceReferences?.length" class="muted">本次结果未记录附件来源和模型信息。</p>
            </div>
            <p class="analysis-guidance">辅助分析供护理人员参考，护理安排由主管结合实际情况决定。</p>
            <div
              v-if="
                auth.can('report:review') && report.reviewStatus === 'PENDING' && report.executionStatus === 'SUCCEEDED'
              "
              class="review-actions"
            >
              <button class="btn primary" @click="openReview('CONFIRMED')">
                <UiIcon name="check-circle" :size="18" />确认结果</button
              ><button class="btn" @click="openReview('NEEDS_MORE_INPUT')">要求补充资料</button
              ><button class="reject-link" @click="openReview('REJECTED')">驳回结果</button>
            </div>
          </section>
        </aside>
      </div>
    </template>
    <UiModal
      :open="reviewOpen"
      :title="decision === 'CONFIRMED' ? '确认分析结果' : decision === 'REJECTED' ? '驳回分析结果' : '要求补充资料'"
      @close="!reviewing && (reviewOpen = false)"
      ><form class="page-stack" @submit.prevent="confirmReview">
        <p class="review-version">
          审核版本：输入 r{{ expected.revision }} · 分析 a{{ expected.attempt }} · 结果 v{{ expected.resultVersion }}
        </p>
        <label class="field review-comment"
          >{{ decision === 'CONFIRMED' ? '审核意见（选填）' : decision === 'REJECTED' ? '驳回原因' : '需要补充的资料'
          }}<textarea
            v-model="comment"
            rows="4"
            maxlength="1000"
            :disabled="reviewing"
            placeholder="请记录审核依据或下一步需要补充的信息"
          ></textarea>
        </label>
        <p v-if="validation || reviewError" class="review-error error-state" role="alert">
          {{ validation || reviewError }}
        </p>
        <div class="modal-actions">
          <button class="btn" type="button" :disabled="reviewing" @click="reviewOpen = false">返回</button
          ><button class="btn primary" :disabled="reviewing">
            {{ reviewing ? '提交中…' : reviewLabels[decision] }}
          </button>
        </div>
      </form></UiModal
    >
  </div>
</template>
<style scoped>
.page-stack {
  gap: 16px;
}
.report-breadcrumb {
  display: flex;
  align-items: center;
  gap: 14px;
  color: var(--ui-muted);
  font-size: 13px;
}
.report-breadcrumb a {
  color: var(--ui-muted);
  text-decoration: none;
}
.report-overview {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 18px 20px;
}
.report-avatar {
  width: 56px;
  height: 56px;
  font-size: 21px;
  border: 5px solid var(--ui-surface);
  box-shadow: 0 0 0 1px var(--ui-border);
}
.overview-heading {
  flex: 1;
}
.resident-name {
  font-size: 13px;
  color: var(--ui-blue);
  text-decoration: none;
}
.overview-heading h1 {
  font-size: 22px;
  font-weight: 700;
  margin: 5px 0 7px;
}
.overview-heading p {
  margin: 0;
  font-size: 12px;
  color: var(--ui-muted);
}
.overview-heading p span {
  padding: 0 10px;
}
.report-tabs {
  align-self: flex-start;
}
.report-tabs span {
  font-size: 12px;
  margin-left: 6px;
}
.report-columns {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 16px;
  align-items: start;
}
.report-main,
.report-aside {
  display: grid;
  gap: 16px;
  min-width: 0;
}
.report-aside {
  position: sticky;
  top: 24px;
}
.report-result {
  padding: 20px;
}
.result-heading {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 18px;
}
.result-heading h2 {
  font-size: 19px;
  font-weight: 700;
  margin: 0;
}
.result-icon {
  height: 40px;
  width: 40px;
  display: grid;
  place-items: center;
  background: var(--ui-mist);
  border-radius: 50%;
  color: var(--ui-blue);
}
.status-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12px;
  margin: 12px 0;
}
.status-row > span:first-child {
  color: var(--ui-muted);
}
.summary-text {
  white-space: pre-wrap;
  font-size: 14px;
  line-height: 1.75;
  border-top: 1px dashed var(--ui-border);
  margin-top: 18px;
  padding-top: 18px;
  overflow-wrap: anywhere;
}
.source-note {
  display: flex;
  gap: 10px;
  margin-top: 16px;
  padding: 14px;
  border-radius: 12px;
  background: var(--ui-cream);
  font-size: 12px;
  line-height: 1.65;
  color: var(--ui-muted);
}
.source-note > svg {
  flex: none;
  margin-top: 3px;
}
.analysis-guidance {
  font-size: 12px;
  color: var(--ui-muted);
  line-height: 1.65;
  margin: 20px 0 0;
}
.empty-result {
  text-align: center;
  padding: 22px 4px 8px;
  color: var(--ui-muted);
  font-size: 13px;
  line-height: 1.7;
}
.review-actions {
  display: grid;
  gap: 10px;
  border-top: 1px solid var(--ui-border);
  padding-top: 16px;
  margin-top: 16px;
}
.reject-link {
  border: 0;
  background: none;
  padding: 8px;
  color: var(--ui-muted);
  cursor: pointer;
  font-size: 12px;
}
.report-submit {
  display: flex;
  gap: 14px;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
}
.report-submit > span {
  font-size: 12px;
}
.report-submit > div {
  display: flex;
  gap: 10px;
  margin-left: auto;
}
.reviews-panel {
  padding: 18px 20px;
}
.reviews-panel .panel-head {
  padding: 0;
  margin-bottom: 16px;
}
.reviews-panel h2 {
  font-weight: 700;
  font-size: 20px;
  margin: 0;
}
.no-reviews {
  font-size: 13px;
  line-height: 1.65;
}
.review-record {
  padding: 16px 0;
  border-top: 1px dashed var(--ui-border);
}
.review-record-head {
  display: flex;
  align-items: center;
  gap: 12px;
}
.review-record-head > span:last-child {
  margin-left: auto;
}
.review-record-head strong {
  font-weight: 500;
  font-size: 13px;
}
.review-record-head small {
  display: block;
  font-size: 12px;
  color: var(--ui-muted);
  margin-top: 6px;
}
.review-record p {
  font-size: 13px;
  line-height: 1.65;
  margin: 12px 0;
  white-space: pre-wrap;
}
.review-meta {
  font-size: 12px;
}
.revision-notice {
  background: var(--ui-mist);
  display: flex;
  gap: 15px;
  padding: 20px;
  border-radius: 16px;
  font-size: 13px;
}
.revision-notice svg {
  flex: none;
}
.revision-notice p {
  font-size: 12px;
  line-height: 1.65;
  margin-bottom: 0;
  color: var(--ui-muted);
}
.action-notice {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--ui-success);
  font-size: 13px;
}
.analysis-progress {
  padding: 18px 0;
  font-size: 13px;
}
.analysis-progress p {
  line-height: 1.65;
  font-size: 12px;
  color: var(--ui-muted);
}
.pulse-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  background: var(--ui-blue);
  border-radius: 50%;
  margin-right: 10px;
  animation: pulse 1.6s ease-in-out infinite;
}
.review-version {
  font-size: 12px;
  background: var(--ui-mist);
  padding: 16px;
  border-radius: 12px;
  margin: 0;
}
.modal-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
#report-input,
#report-result,
#report-reviews {
  scroll-margin-top: 16px;
  outline: 0;
  transition:
    border-color var(--ui-motion-base),
    box-shadow var(--ui-motion-base);
}
:is(#report-input, #report-result, #report-reviews):focus {
  border-color: var(--ui-glass);
  box-shadow: 0 0 0 4px #88a8d926;
}
@keyframes pulse {
  50% {
    opacity: 0.35;
  }
}
@media (prefers-reduced-motion: reduce) {
  .pulse-dot {
    animation: none;
  }
}
@media (max-width: 1150px) {
  .report-columns {
    grid-template-columns: minmax(0, 1fr) 290px;
  }
}
@media (max-width: 900px) {
  .report-columns {
    grid-template-columns: 1fr;
  }
  .report-aside {
    position: static;
  }
  .report-overview {
    flex-wrap: wrap;
  }
}
@media (max-width: 600px) {
  .report-overview {
    padding: 20px;
    gap: 14px;
  }
  .report-avatar {
    width: 54px;
    height: 54px;
  }
  .overview-heading h1 {
    font-size: 20px;
  }
  .report-overview > .btn {
    margin-left: auto;
  }
}
.evidence {
  display: grid;
  gap: 9px;
  font-size: 13px;
  line-height: 1.65;
  overflow-wrap: anywhere;
  margin: 12px 0;
}
.evidence article,
.evidence details,
.evidence .warning {
  background: var(--ui-soft);
  border-radius: 9px;
  padding: 10px 12px;
}
.evidence .warning {
  color: var(--ui-danger);
  background: var(--ui-cream);
}
.evidence summary {
  cursor: pointer;
  color: var(--ui-blue);
}
</style>
