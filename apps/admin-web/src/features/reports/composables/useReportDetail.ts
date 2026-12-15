import { computed, onMounted, onScopeDispose, ref, toValue, watch, type MaybeRefOrGetter } from 'vue'
import { reportsApi, type ReportEvidence, type Report, type ReviewDecision } from '../api/reports'
import { useReportInput, type ReportInputMode } from './useReportInput'

const REPORT_POLL_INTERVAL_MS = 4000

export interface ReportVersion {
  revision: number
  attempt: number
  resultVersion: number
  version: number
}

type ReviewResult = 'success' | 'conflict' | 'error' | 'ignored'

function isAnalyzingReport(report?: Report | null): boolean {
  return !!report && ['SUBMITTING', 'QUEUED', 'RUNNING'].includes(report.executionStatus)
}

function needsNewReportRevision(report?: Report | null): boolean {
  return (
    report?.currentInput.locked === true &&
    (report.reviewStatus === 'NEEDS_MORE_INPUT' || report.executionStatus === 'NEEDS_INPUT')
  )
}

function isReportInputEditable(report?: Report | null): boolean {
  if (!report || isAnalyzingReport(report)) return false
  if (report.reviewStatus === 'PENDING' || report.reviewStatus === 'CONFIRMED') return false
  return !report.currentInput.locked
}

function canRetryPersistedRevision(report?: Report | null): boolean {
  return report?.executionStatus === 'FAILED' && report.currentInput.locked && !needsNewReportRevision(report)
}

function isVersionConflict(error: any): boolean {
  return error?.status === 409 || error?.code === 'VERSION_CONFLICT'
}

function inputMode(report: Report): ReportInputMode {
  if (needsNewReportRevision(report)) return 'new-revision'
  return isReportInputEditable(report) ? 'edit' : 'readonly'
}

/** 详情请求、轮询、提交和审核的统一生命周期与版本保护。 */
export function useReportDetail(reportId: MaybeRefOrGetter<number>) {
  const report = ref<Report | null>(null)
  const evidence = ref<ReportEvidence>()
  const evidenceError = ref('')
  const evidenceLoading = ref(false)
  const initialLoading = ref(true)
  const refreshing = ref(false)
  const detailError = ref<{ message: string; status?: number } | null>(null)
  const refreshError = ref('')
  const actionError = ref('')
  const actionNotice = ref('')
  const reviewError = ref('')
  const saving = ref(false)
  const submitting = ref(false)
  const reviewing = ref(false)

  const input = useReportInput()
  let disposed = false
  let loadGeneration = 0
  let mutationGeneration = 0
  let pollTimer: ReturnType<typeof setTimeout> | null = null

  const inputEditable = computed(() => isReportInputEditable(report.value))
  const needsNewRevision = computed(() => needsNewReportRevision(report.value))
  const retryFailed = computed(() => canRetryPersistedRevision(report.value))
  const isAnalyzing = computed(() => isAnalyzingReport(report.value))
  const busy = computed(() => saving.value || submitting.value || reviewing.value || input.uploading.value)
  const canSubmit = computed(() => {
    const current = report.value
    if (!current || busy.value || isAnalyzingReport(current)) return false
    if (current.reviewStatus === 'PENDING' || current.reviewStatus === 'CONFIRMED') return false
    if (retryFailed.value) return true
    return (inputEditable.value || needsNewRevision.value) && input.hasInput.value
  })

  function clearPoll() {
    if (pollTimer !== null) {
      clearTimeout(pollTimer)
      pollTimer = null
    }
  }

  function currentLoad(generation: number, id: number) {
    return !disposed && generation === loadGeneration && id === toValue(reportId)
  }

  function currentMutation(generation: number, id: number) {
    return !disposed && generation === mutationGeneration && id === toValue(reportId)
  }

  function schedulePoll(generation: number, id: number) {
    clearPoll()
    if (!currentLoad(generation, id) || !isAnalyzing.value) return
    pollTimer = setTimeout(() => {
      pollTimer = null
      if (currentLoad(generation, id)) void load()
    }, REPORT_POLL_INTERVAL_MS)
  }

  async function loadEvidence(snapshot: Report, generation: number) {
    evidence.value = undefined
    evidenceError.value = ''
    evidenceLoading.value = snapshot.currentResultVersion > 0 && !isAnalyzingReport(snapshot)
    if (!evidenceLoading.value) return
    try {
      const data = await reportsApi.result(snapshot.id)
      if (!currentLoad(generation, snapshot.id)) return
      if (
        data?.reportId !== snapshot.id ||
        data.inputRevision !== snapshot.currentRevision ||
        data.attempt !== snapshot.currentAttempt ||
        data.resultVersion !== snapshot.currentResultVersion ||
        data.version !== snapshot.version
      ) {
        evidenceError.value = '报告版本已变化，请刷新后核对分析依据。'
        return
      }
      evidence.value = data
    } catch (e) {
      if (currentLoad(generation, snapshot.id))
        evidenceError.value = e instanceof Error ? e.message : '无法加载分析依据'
    } finally {
      if (currentLoad(generation, snapshot.id)) evidenceLoading.value = false
    }
  }

  async function load() {
    if (disposed) return
    const id = toValue(reportId)
    const generation = ++loadGeneration
    evidenceLoading.value = false
    clearPoll()

    if (!Number.isInteger(id) || id <= 0) {
      report.value = null
      detailError.value = { message: '报告编号无效', status: 404 }
      initialLoading.value = false
      refreshing.value = false
      return
    }

    const isInitial = !report.value || report.value.id !== id
    if (isInitial) {
      report.value = null
      initialLoading.value = true
    } else {
      refreshing.value = true
    }
    detailError.value = null
    refreshError.value = ''

    try {
      const data = await reportsApi.get(id)
      if (!currentLoad(generation, id)) return
      report.value = data
      void loadEvidence(data, generation)
      input.syncFromReport(data, inputMode(data))
    } catch (error: any) {
      if (!currentLoad(generation, id)) return
      const message = error?.message ?? '报告加载失败，请重试'
      if (isInitial) {
        detailError.value = { message, status: typeof error?.status === 'number' ? error.status : undefined }
      } else {
        refreshError.value = message
      }
    } finally {
      if (currentLoad(generation, id)) {
        initialLoading.value = false
        refreshing.value = false
        schedulePoll(generation, id)
      }
    }
  }

  function mutationError(error: any, fallback: string) {
    const conflict = isVersionConflict(error)
    actionError.value = conflict ? '报告版本已变化，已重新加载，请核对最新版本后再操作。' : (error?.message ?? fallback)
    return conflict
  }

  async function saveDraft(): Promise<boolean> {
    const id = toValue(reportId)
    if (!inputEditable.value || busy.value || disposed) return false
    const mutation = ++mutationGeneration
    saving.value = true
    actionError.value = ''
    actionNotice.value = ''
    try {
      await reportsApi.saveInput(id, input.buildPayload())
      if (!currentMutation(mutation, id)) return false
      actionNotice.value = '草稿已保存'
      await load()
      return currentMutation(mutation, id)
    } catch (error: any) {
      if (!currentMutation(mutation, id)) return false
      if (mutationError(error, '草稿保存失败，请重试')) await load()
      return false
    } finally {
      if (currentMutation(mutation, id)) saving.value = false
    }
  }

  async function submit(): Promise<boolean> {
    const id = toValue(reportId)
    if (!canSubmit.value || disposed) return false
    const mutation = ++mutationGeneration
    const retrying = retryFailed.value
    let createdRevision = false
    let submitAttempted = false
    submitting.value = true
    actionError.value = ''
    actionNotice.value = ''

    try {
      if (needsNewRevision.value) {
        await reportsApi.createRevision(id, input.buildPayload())
        if (!currentMutation(mutation, id)) return false
        createdRevision = true
      } else if (inputEditable.value && !retrying) {
        await reportsApi.saveInput(id, input.buildPayload())
        if (!currentMutation(mutation, id)) return false
      }

      submitAttempted = true
      const result = await reportsApi.submit(id)
      if (!currentMutation(mutation, id)) return false
      actionNotice.value = `已提交第 ${result.revision} 版输入，第 ${result.attempt} 次分析`
      await load()
      return currentMutation(mutation, id)
    } catch (error: any) {
      if (!currentMutation(mutation, id)) return false
      const conflict = mutationError(error, '提交分析失败，请重试')
      // 新版本或 submit 请求已经发出时，即使响应失败也先核对服务端状态，避免重复创建/提交。
      if (conflict || createdRevision || submitAttempted) await load()
      return false
    } finally {
      if (currentMutation(mutation, id)) submitting.value = false
    }
  }

  async function review(
    decision: ReviewDecision,
    comment: string | undefined,
    expected: ReportVersion
  ): Promise<ReviewResult> {
    const id = toValue(reportId)
    if (!report.value || reviewing.value || disposed) return 'ignored'
    const mutation = ++mutationGeneration
    reviewing.value = true
    reviewError.value = ''
    actionError.value = ''
    actionNotice.value = ''
    try {
      await reportsApi.review(id, decision, comment, expected)
      if (!currentMutation(mutation, id)) return 'ignored'
      actionNotice.value = '审核结论已提交'
      await load()
      return currentMutation(mutation, id) ? 'success' : 'ignored'
    } catch (error: any) {
      if (!currentMutation(mutation, id)) return 'ignored'
      if (isVersionConflict(error)) {
        reviewError.value = '审核时报告版本已变化，请根据最新输入、尝试和结果版本重新审核。'
        actionError.value = reviewError.value
        await load()
        return 'conflict'
      }
      reviewError.value = error?.message ?? '审核提交失败，请重试'
      return 'error'
    } finally {
      if (currentMutation(mutation, id)) reviewing.value = false
    }
  }

  watch(
    () => toValue(reportId),
    (next, previous) => {
      if (next === previous) return
      mutationGeneration += 1
      saving.value = false
      submitting.value = false
      reviewing.value = false
      report.value = null
      actionError.value = ''
      actionNotice.value = ''
      reviewError.value = ''
      void load()
    }
  )

  onMounted(load)
  onScopeDispose(() => {
    disposed = true
    loadGeneration += 1
    mutationGeneration += 1
    clearPoll()
  })

  return {
    report,
    evidence,
    evidenceError,
    evidenceLoading,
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
    ...input,
    load,
    saveDraft,
    submit,
    review
  }
}
