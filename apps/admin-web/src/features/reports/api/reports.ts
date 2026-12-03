import { http } from '@/shared/api/http'

export type ExecutionStatus =
  | 'DRAFT' | 'SUBMITTING' | 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'NEEDS_INPUT' | 'CANCELLED'
export type ReviewStatus = 'NOT_READY' | 'PENDING' | 'NEEDS_MORE_INPUT' | 'CONFIRMED' | 'REJECTED'

export interface ReportFile { fileId: number; originalName: string; contentType: string; sizeBytes: number }
export interface ReportInput { revision: number; status: string; manualText?: string; files: ReportFile[]; locked: boolean }
export interface ReportReview {
  decision: 'CONFIRMED' | 'REJECTED' | 'NEEDS_MORE_INPUT'
  comment?: string
  reviewerName: string
  createdAt: string
  inputRevision: number
  attempt: number
  resultVersion: number
}
export interface Report {
  id: number
  residentId: number
  residentName?: string
  title: string
  currentRevision: number
  executionStatus: ExecutionStatus
  reviewStatus: ReviewStatus
  currentAttempt: number
  currentResultVersion: number
  summary?: string
  submittedAt?: string
  version?: number
  currentInput: ReportInput
  reviews: ReportReview[]
}
export interface ReportListItem {
  id: number
  residentId: number
  residentName?: string
  title: string
  executionStatus: ExecutionStatus
  reviewStatus: ReviewStatus
  currentRevision: number
  updatedAt?: string
}
export interface PageResult<T> { items: T[]; page: number; size: number; total: number }
export interface MetricInput { name: string; rawValue: string; unit?: string; referenceText?: string }

export const reportsApi = {
  list: (params: { residentId?: number; reviewStatus?: string; page?: number; size?: number }) =>
    http.get<PageResult<ReportListItem>>('/reports', params),
  get: (id: number) => http.get<Report>(`/reports/${id}`),
  create: (residentId: number, title: string) => http.post<{ id: number }>('/reports', { residentId, title }),

  upload: async (file: File): Promise<{ id: number; originalName: string; sha256: string }> => {
    const form = new FormData()
    form.append('file', file)
    form.append('purpose', 'REPORT_INPUT')
    // 上传走 multipart，不能复用 JSON 客户端；CSRF 头仍由同一 Cookie 提供
    const { ensureCsrf } = await import('@/shared/api/http')
    await ensureCsrf()
    const token = document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/)?.[1]
    const response = await fetch('/api/v1/files', {
      method: 'POST',
      body: form,
      credentials: 'same-origin',
      headers: token ? { 'X-XSRF-TOKEN': decodeURIComponent(token) } : {}
    })
    const payload = await response.json().catch(() => null)
    if (!response.ok) {
      throw new Error(payload?.error?.message ?? '上传失败')
    }
    return payload.data
  },

  saveInput: (id: number, body: { manualText?: string; metrics?: MetricInput[]; fileIds?: number[] }) =>
    http.patch(`/reports/${id}/input`, body),
  createRevision: (id: number, body: { manualText?: string; metrics?: MetricInput[]; fileIds?: number[] }) =>
    http.post<{ revision: number }>(`/reports/${id}/revisions`, body),
  submit: (id: number) => http.post<{ reportId: number; revision: number; attempt: number; executionStatus: string }>(`/reports/${id}/submit`),
  /** 审核携带期望版本，服务端据此发现"审核错位"。 */
  review: (id: number, decision: string, comment: string | undefined,
           expected: { revision: number; attempt: number; resultVersion: number }) => {
    const qs = `?expectedRevision=${expected.revision}&expectedAttempt=${expected.attempt}&expectedResultVersion=${expected.resultVersion}`
    return http.post(`/reports/${id}/reviews${qs}`, { decision, comment })
  }
}
