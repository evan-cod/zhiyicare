<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import ZyIcon from '@/shared/components/ZyIcon.vue'
import { reportsApi, type MetricInput, type Report } from '../api/reports'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const report = ref<Report | null>(null)
const loading = ref(false)
const saving = ref(false)
const uploading = ref(false)
const submitting = ref(false)
const form = reactive({ manualText: '', metrics: [] as MetricInput[] })
const uploaded = ref<{ fileId: number; originalName: string; sizeBytes: number }[]>([])
let pollTimer: number | null = null

const reportId = computed(() => Number(route.params.id))

const executionLabel: Record<string, string> = {
  DRAFT: '草稿', SUBMITTING: '提交中', QUEUED: '排队中', RUNNING: '分析中',
  SUCCEEDED: '已分析', FAILED: '分析失败', NEEDS_INPUT: '待补充输入', CANCELLED: '已取消'
}
const reviewLabel: Record<string, string> = {
  NOT_READY: '不可审核', PENDING: '待审核', NEEDS_MORE_INPUT: '主管要求补充',
  CONFIRMED: '已确认', REJECTED: '已驳回'
}

/** 输入是否可编辑：提交后锁定；主管要求补充或 AI 读不出时才允许新建版本。 */
const inputEditable = computed(() => {
  const r = report.value
  if (!r) return false
  if (r.reviewStatus === 'PENDING' || r.reviewStatus === 'CONFIRMED') return false
  if (['SUBMITTING', 'QUEUED', 'RUNNING'].includes(r.executionStatus)) return false
  return !r.currentInput.locked
})
const needsNewRevision = computed(() => report.value?.currentInput.locked === true
  && (report.value.reviewStatus === 'NEEDS_MORE_INPUT' || report.value.executionStatus === 'NEEDS_INPUT'))
const canSubmit = computed(() => {
  const r = report.value
  if (!r) return false
  if (r.reviewStatus === 'PENDING' || r.reviewStatus === 'CONFIRMED') return false
  if (['SUBMITTING', 'QUEUED', 'RUNNING'].includes(r.executionStatus)) return false
  return form.manualText.trim().length > 0 || form.metrics.length > 0 || uploaded.value.length > 0
})
const isAnalyzing = computed(() => report.value
  ? ['SUBMITTING', 'QUEUED', 'RUNNING'].includes(report.value.executionStatus)
  : false)

async function load() {
  loading.value = true
  try {
    const data = await reportsApi.get(reportId.value)
    report.value = data
    // 只在可编辑时把草稿内容回填到表单，避免覆盖用户正在编辑的内容
    if (inputEditable.value) {
      form.manualText = data.currentInput.manualText ?? form.manualText
      if (!form.metrics.length && data.currentInput.files.length) {
        uploaded.value = data.currentInput.files.map((f) => ({
          fileId: f.fileId, originalName: f.originalName, sizeBytes: f.sizeBytes
        }))
      }
    }
  } catch (e: any) {
    ElMessage.error(e?.message ?? '报告加载失败')
  } finally {
    loading.value = false
  }
  schedulePoll()
}

/** 分析中才轮询；终态停止，避免无意义的请求。 */
function schedulePoll() {
  if (pollTimer) {
    window.clearTimeout(pollTimer)
    pollTimer = null
  }
  if (isAnalyzing.value) {
    pollTimer = window.setTimeout(async () => {
      await load()
    }, 4000)
  }
}

async function onFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  if (file.size > 20 * 1024 * 1024) {
    ElMessage.error('单个文件不能超过 20 MiB')
    input.value = ''
    return
  }
  uploading.value = true
  try {
    const meta = await reportsApi.upload(file)
    uploaded.value.push({ fileId: meta.id, originalName: meta.originalName, sizeBytes: file.size })
    ElMessage.success('已上传，提交报告时一并绑定')
  } catch (e: any) {
    ElMessage.error(e?.message ?? '上传失败')
  } finally {
    uploading.value = false
    input.value = ''
  }
}

function addMetric() {
  form.metrics.push({ name: '', rawValue: '', unit: '', referenceText: '' })
}

function removeMetric(index: number) {
  form.metrics.splice(index, 1)
}

function buildPayload() {
  return {
    manualText: form.manualText.trim() || undefined,
    metrics: form.metrics.filter((m) => m.name && m.rawValue),
    fileIds: uploaded.value.map((f) => f.fileId)
  }
}

async function saveDraft() {
  saving.value = true
  try {
    await reportsApi.saveInput(reportId.value, buildPayload())
    ElMessage.success('草稿已保存')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '保存失败')
  } finally {
    saving.value = false
  }
}

async function submit() {
  submitting.value = true
  try {
    if (needsNewRevision.value) {
      const { revision } = await reportsApi.createRevision(reportId.value, buildPayload())
      ElMessage.success(`已创建第 ${revision} 版输入`)
    } else if (inputEditable.value) {
      await reportsApi.saveInput(reportId.value, buildPayload())
    }
    const result = await reportsApi.submit(reportId.value)
    ElMessage.success(`已提交分析（第 ${result.attempt} 次尝试）`)
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '提交失败')
  } finally {
    submitting.value = false
  }
}

async function review(decision: 'CONFIRMED' | 'REJECTED' | 'NEEDS_MORE_INPUT') {
  const r = report.value
  if (!r) return
  let comment = ''
  const titles = { CONFIRMED: '确认分析结果', REJECTED: '驳回分析结果', NEEDS_MORE_INPUT: '要求补充资料' }
  if (decision === 'NEEDS_MORE_INPUT' || decision === 'REJECTED') {
    try {
      const result = await ElMessageBox.prompt(
        decision === 'NEEDS_MORE_INPUT' ? '请说明需要补充的内容（将创建新的输入版本）' : '请填写驳回理由',
        titles[decision],
        { inputPlaceholder: decision === 'NEEDS_MORE_INPUT' ? '如：缺少糖化血红蛋白原报告' : '如：异常项与既往史不符' }
      )
      comment = result.value
    } catch {
      return
    }
    if (!comment.trim()) {
      ElMessage.warning('必须填写说明')
      return
    }
  } else {
    try {
      await ElMessageBox.confirm('确认接受当前版本的分析结果？确认后如需调整护理计划，请另行操作。', titles[decision])
    } catch {
      return
    }
  }
  try {
    await reportsApi.review(r.id, decision, comment || undefined, {
      revision: r.currentRevision,
      attempt: r.currentAttempt,
      resultVersion: r.currentResultVersion
    })
    ElMessage.success('审核已提交')
    await load()
  } catch (e: any) {
    ElMessage.error(e?.message ?? '审核失败')
  }
}

onMounted(load)
onBeforeUnmount(() => {
  if (pollTimer) window.clearTimeout(pollTimer)
})
</script>

<template>
  <div class="page" v-loading="loading">
    <div class="page-head">
      <div>
        <button class="back" type="button" @click="router.push('/reports')">
          <ZyIcon name="chevron" :size="14" class="back-icon" />返回报告列表
        </button>
        <h2 class="page-title" style="margin-top: 10px">{{ report?.title ?? '加载中' }}</h2>
        <div class="page-sub" v-if="report">
          {{ report.residentName }} · 第 {{ report.currentRevision }} 版输入 · 第 {{ report.currentAttempt }} 次尝试
        </div>
      </div>
      <div class="head-tags" v-if="report">
        <el-tag size="large" :type="isAnalyzing ? 'warning' : report.executionStatus === 'SUCCEEDED' ? 'success' : 'info'">
          {{ executionLabel[report.executionStatus] ?? report.executionStatus }}
        </el-tag>
        <el-tag size="large" :type="report.reviewStatus === 'PENDING' ? 'warning' : report.reviewStatus === 'CONFIRMED' ? 'success'
          : report.reviewStatus === 'REJECTED' ? 'danger' : 'info'">
          {{ reviewLabel[report.reviewStatus] ?? report.reviewStatus }}
        </el-tag>
      </div>
    </div>

    <el-alert v-if="needsNewRevision" type="warning" :closable="false" show-icon style="margin-bottom: 16px"
      title="当前版本已锁定"
      :description="report?.reviewStatus === 'NEEDS_MORE_INPUT'
        ? '主管要求补充资料。补充后提交将创建新的输入版本，旧版本与分析结果会保留。'
        : 'AI 无法读取部分输入。补充后提交将创建新的输入版本。'" />

    <div class="detail-grid">
      <div class="panel">
        <div class="panel-head">
          <span>报告输入</span>
          <span class="muted" v-if="report?.currentInput.locked">已提交，不可修改</span>
        </div>
        <div class="panel-body">
          <div class="field-label">上传文件（PDF / 图片 / 文本，单个 ≤ 20 MiB）</div>
          <div class="upload-row">
            <el-upload :show-file-list="false" :auto-upload="false" :on-change="onFileChange" accept=".pdf,.png,.jpg,.jpeg,.webp,.txt">
              <el-button :loading="uploading" :disabled="!inputEditable && !needsNewRevision">
                <ZyIcon name="file" :size="15" style="margin-right: 6px" />选择文件
              </el-button>
            </el-upload>
            <span class="muted">上传后需提交才会绑定到本报告</span>
          </div>
          <div v-if="uploaded.length" class="file-list">
            <div v-for="f in uploaded" :key="f.fileId" class="file-item">
              <span class="file-icon"><ZyIcon name="file" :size="14" /></span>
              <span class="file-name">{{ f.originalName }}</span>
              <span class="muted">{{ (f.sizeBytes / 1024).toFixed(1) }} KB</span>
            </div>
          </div>

          <div class="field-label" style="margin-top: 18px">手工文字描述</div>
          <el-input v-model="form.manualText" type="textarea" :rows="4" maxlength="4000" show-word-limit
            :disabled="!inputEditable && !needsNewRevision"
            placeholder="如：老人自述近两周头晕，晨起明显" />

          <div class="field-label" style="margin-top: 18px; display: flex; justify-content: space-between; align-items: center">
            <span>手工录入指标</span>
            <el-button v-if="inputEditable || needsNewRevision" size="small" @click="addMetric">添加指标</el-button>
          </div>
          <div v-for="(metric, index) in form.metrics" :key="index" class="metric-row">
            <el-input v-model="metric.name" placeholder="指标名，如血压" style="width: 130px" />
            <el-input v-model="metric.rawValue" placeholder="原值，如 150/95" style="width: 130px" />
            <el-input v-model="metric.unit" placeholder="单位" style="width: 90px" />
            <el-input v-model="metric.referenceText" placeholder="参考区间（可选）" style="width: 150px" />
            <el-button link type="danger" @click="removeMetric(index)">删除</el-button>
          </div>
          <div v-if="!form.metrics.length" class="muted">未录入指标时，仅依赖文件与文字</div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <span>分析结果与审核</span>
          <span class="head-icon"><ZyIcon name="sparkle" :size="15" /></span>
        </div>
        <div class="panel-body">
          <div v-if="isAnalyzing" class="analyzing">
            <div class="analyzing-head">
              <span class="pulse-dot" />
              <span>{{ report?.executionStatus === 'SUBMITTING' ? '正在提交至分析服务' : 'AI 正在分析，页面会自动刷新' }}</span>
            </div>
            <el-progress :percentage="100" :indeterminate="true" :show-text="false" />
          </div>

          <template v-else-if="report?.executionStatus === 'SUCCEEDED'">
            <div class="summary-box">
              <div class="summary-label">分析摘要</div>
              <div class="summary">{{ report.summary || '分析已完成' }}</div>
            </div>

            <div v-if="report.reviewStatus === 'PENDING' && auth.can('report:review')" class="review-actions">
              <el-button type="primary" @click="review('CONFIRMED')">确认结果</el-button>
              <el-button @click="review('NEEDS_MORE_INPUT')">要求补充资料</el-button>
              <el-button type="danger" plain @click="review('REJECTED')">驳回</el-button>
            </div>
            <div v-else-if="report.reviewStatus === 'PENDING'" class="pending-note">
              <ZyIcon name="clock" :size="15" />等待护理主管审核
            </div>
          </template>

          <div v-else class="empty-result">
            <span class="empty-art"><ZyIcon :name="report?.executionStatus === 'NEEDS_INPUT' ? 'file' : 'sparkle'" :size="22" /></span>
            <p v-if="report?.executionStatus === 'NEEDS_INPUT'">AI 无法读取部分输入，请补充后重新提交</p>
            <p v-else-if="report?.executionStatus === 'FAILED'">分析失败，可修正输入后重新提交</p>
            <p v-else>尚未提交分析</p>
          </div>

          <div v-if="report?.reviews.length" class="history">
            <div class="history-title">审核记录</div>
            <div v-for="(item, index) in report.reviews" :key="index" class="history-item">
              <div class="history-head">
                <span class="history-decision" :class="item.decision.toLowerCase()">
                  {{ { CONFIRMED: '确认', REJECTED: '驳回', NEEDS_MORE_INPUT: '要求补充' }[item.decision] }}
                </span>
                <span class="muted">第 {{ item.inputRevision }} 版 · 第 {{ item.attempt }} 次 · v{{ item.resultVersion }}</span>
              </div>
              <div v-if="item.comment" class="history-comment">{{ item.comment }}</div>
              <div class="muted">{{ item.reviewerName }} · {{ item.createdAt?.replace('T', ' ') }}</div>
            </div>
          </div>
        </div>
      </div>
    </div>

    <div class="footer-actions" v-if="report">
      <el-button v-if="inputEditable" :loading="saving" @click="saveDraft">保存草稿</el-button>
      <el-button type="primary" :loading="submitting" :disabled="!canSubmit" @click="submit">
        {{ needsNewRevision ? '保存为新版本并提交' : '提交分析' }}
      </el-button>
    </div>
  </div>
</template>

<style scoped>
.back {
  display: inline-flex; align-items: center; gap: 2px;
  background: none; border: none; cursor: pointer; font-family: inherit;
  color: var(--zyyh-muted); font-size: 12.5px; padding: 0;
}
.back:hover { color: var(--zyyh-ink); }
.back-icon { transform: rotate(180deg); }

.detail-grid { display: grid; gap: 16px; grid-template-columns: 1.15fr .85fr; align-items: start; }
@media (max-width: 1080px) { .detail-grid { grid-template-columns: 1fr; } }
.head-tags { display: flex; gap: 8px; }
.muted { color: var(--zyyh-muted); font-size: 12px; }
.field-label { font-size: 12.5px; color: var(--zyyh-muted); margin-bottom: 8px; }
.upload-row { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }

.file-list { margin-top: 10px; display: grid; gap: 6px; }
.file-item {
  display: flex; align-items: center; gap: 9px;
  background: var(--zyyh-bg-2); border-radius: 12px; padding: 8px 12px; font-size: 13px;
}
.file-icon {
  width: 24px; height: 24px; border-radius: 8px; display: grid; place-items: center;
  background: #fff; color: var(--zyyh-lilac-ink); flex: none;
}
.file-name { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.metric-row { display: flex; gap: 6px; align-items: center; margin-bottom: 6px; flex-wrap: wrap; }

.analyzing { padding: 6px 0; }
.analyzing-head { display: flex; align-items: center; gap: 9px; font-size: 13px; color: var(--zyyh-ink-2); margin-bottom: 12px; }
.pulse-dot {
  width: 8px; height: 8px; border-radius: 50%; background: #d9a24a; flex: none;
  animation: pulse-dot 1.4s ease-in-out infinite;
}
@keyframes pulse-dot {
  0%, 100% { box-shadow: 0 0 0 0 rgba(217, 162, 74, .5); }
  50% { box-shadow: 0 0 0 5px rgba(217, 162, 74, 0); }
}

.summary-box { background: var(--zyyh-lilac-soft); border-radius: 18px; padding: 16px 18px; }
.summary-label { font-size: 11px; color: var(--zyyh-lilac-ink); font-weight: 600; margin-bottom: 6px; letter-spacing: .04em; }
.summary { font-size: 13.5px; line-height: 1.75; white-space: pre-wrap; color: var(--zyyh-ink-2); }

.review-actions { display: flex; gap: 8px; margin-top: 18px; flex-wrap: wrap; }
.pending-note {
  display: flex; align-items: center; gap: 8px; margin-top: 16px;
  font-size: 12.5px; color: var(--zyyh-amber-ink); background: var(--zyyh-amber-soft);
  border-radius: 12px; padding: 9px 13px;
}

.empty-result { text-align: center; padding: 26px 0 10px; }
.empty-art {
  width: 44px; height: 44px; border-radius: 16px; display: inline-grid; place-items: center;
  background: var(--zyyh-bg-2); color: var(--zyyh-faint); margin-bottom: 10px;
}
.empty-result p { margin: 0; font-size: 12.5px; color: var(--zyyh-muted); }

.history { margin-top: 22px; border-top: 1px solid var(--zyyh-line-soft); padding-top: 16px; }
.history-title { font-weight: 600; margin-bottom: 12px; font-size: 12.5px; color: var(--zyyh-ink-2); }
.history-item { border-left: 2px solid var(--zyyh-line); padding: 2px 0 12px 12px; font-size: 13px; }
.history-head { display: flex; justify-content: space-between; gap: 8px; align-items: center; margin-bottom: 3px; }
.history-decision { font-weight: 600; font-size: 12.5px; }
.history-decision.confirmed { color: var(--zyyh-mint-ink); }
.history-decision.rejected { color: var(--zyyh-danger); }
.history-decision.needs_more_input { color: var(--zyyh-amber-ink); }
.history-comment { margin: 4px 0 6px; font-size: 12.5px; color: var(--zyyh-ink-2); }

.footer-actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 18px; }
</style>
