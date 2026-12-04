import { computed, onScopeDispose, ref } from 'vue'
import { reportsApi, type MetricInput, type Report } from '../api/reports'

export const MAX_REPORT_FILE_BYTES = 20 * 1024 * 1024

export interface ReportDraftFile {
  fileId: number
  originalName: string
  sizeBytes: number
}

export type ReportInputMode = 'edit' | 'new-revision' | 'readonly'

export function validateReportFile(file: File): string {
  if (file.size > MAX_REPORT_FILE_BYTES) return '单个文件不能超过 20 MiB'
  return ''
}

/** 草稿输入与原生文件选择共用；上传本身仍只调用既有 reportsApi.upload。 */
export function useReportInput() {
  const manualText = ref('')
  const metrics = ref<MetricInput[]>([])
  const uploaded = ref<ReportDraftFile[]>([])
  const uploading = ref(false)
  const uploadError = ref('')
  const uploadNotice = ref('')

  let disposed = false
  let uploadRequest = 0
  let hydratedKey = ''

  const hasInput = computed(
    () =>
      manualText.value.trim().length > 0 ||
      uploaded.value.length > 0 ||
      metrics.value.some((metric) => metric.name.trim() && metric.rawValue.trim())
  )

  /** 仅在报告、revision 或编辑模式变化时回填，轮询不会覆盖用户正在输入的内容。 */
  function syncFromReport(report: Report, mode: ReportInputMode) {
    const key = `${report.id}:${report.currentRevision}:${mode}`
    if (key === hydratedKey) return
    hydratedKey = key
    uploadRequest += 1
    uploading.value = false
    uploadError.value = ''
    uploadNotice.value = ''
    manualText.value = mode === 'edit' ? (report.currentInput.manualText ?? '') : ''
    metrics.value = []
    uploaded.value =
      mode === 'edit'
        ? report.currentInput.files.map((file) => ({
            fileId: file.fileId,
            originalName: file.originalName,
            sizeBytes: file.sizeBytes
          }))
        : []
  }

  function buildPayload() {
    return {
      manualText: manualText.value.trim() || undefined,
      metrics: metrics.value.filter((metric) => metric.name.trim() && metric.rawValue.trim()),
      fileIds: uploaded.value.map((file) => file.fileId)
    }
  }

  async function upload(file: File): Promise<boolean> {
    const validationError = validateReportFile(file)
    uploadError.value = validationError
    uploadNotice.value = ''
    if (validationError || disposed || uploading.value) return false

    const request = ++uploadRequest
    uploading.value = true
    try {
      const metadata = await reportsApi.upload(file)
      if (disposed || request !== uploadRequest) return false
      uploaded.value = [
        ...uploaded.value,
        { fileId: metadata.id, originalName: metadata.originalName, sizeBytes: file.size }
      ]
      uploadNotice.value = '文件已上传，保存草稿或提交分析时绑定到报告'
      return true
    } catch (error: any) {
      if (!disposed && request === uploadRequest) uploadError.value = error?.message ?? '文件上传失败，请重试'
      return false
    } finally {
      if (!disposed && request === uploadRequest) uploading.value = false
    }
  }

  onScopeDispose(() => {
    disposed = true
    uploadRequest += 1
  })

  return {
    manualText,
    metrics,
    uploaded,
    uploading,
    uploadError,
    uploadNotice,
    hasInput,
    syncFromReport,
    buildPayload,
    upload
  }
}
