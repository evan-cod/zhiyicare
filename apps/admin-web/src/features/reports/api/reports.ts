import { http } from '@/shared/api/http'
import type { PageResult } from '@/shared/types'

export type ExecutionStatus =
  'DRAFT' | 'SUBMITTING' | 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'NEEDS_INPUT' | 'CANCELLED'
export type ReviewStatus = 'NOT_READY' | 'PENDING' | 'NEEDS_MORE_INPUT' | 'CONFIRMED' | 'REJECTED'
export type ReviewDecision = 'CONFIRMED' | 'REJECTED' | 'NEEDS_MORE_INPUT'

export interface ReportFile {
  fileId: number
  originalName: string
  contentType: string
  sizeBytes: number
}

export interface ReportInput {
  revision: number
  status: string
  manualText?: string
  files: ReportFile[]
  locked: boolean
}

export interface ReportReview {
  decision: ReviewDecision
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

export interface MetricInput {
  name: string
  rawValue: string
  unit?: string
  referenceText?: string
}

export interface UploadedFile {
  id: number
  originalName: string
  sha256: string
}

export const reportsApi = {
  list: (params: { residentId?: number; reviewStatus?: string; page?: number; size?: number }) =>
    http.get<PageResult<ReportListItem>>('/reports', params),
  get: (id: number) => http.get<Report>(`/reports/${id}`),
  create: (residentId: number, title: string) => http.post<{ id: number }>('/reports', { residentId, title }),

  /** 上传走 multipart，由共享客户端统一取 CSRF Cookie 与错误归一化。 */
  upload: (file: File) => {
    const form = new FormData()
    form.append('file', file)
    form.append('purpose', 'REPORT_INPUT')
    return http.upload<UploadedFile>('/files', form)
  },

  saveInput: (id: number, body: { manualText?: string; metrics?: MetricInput[]; fileIds?: number[] }) =>
    http.patch(`/reports/${id}/input`, body),
  createRevision: (id: number, body: { manualText?: string; metrics?: MetricInput[]; fileIds?: number[] }) =>
    http.post<{ revision: number }>(`/reports/${id}/revisions`, body),
  submit: (id: number) =>
    http.post<{ reportId: number; revision: number; attempt: number; executionStatus: string }>(
      `/reports/${id}/submit`
    ),
  /** 审核携带期望版本，服务端据此发现「审核错位」。 */
  review: (
    id: number,
    decision: ReviewDecision,
    comment: string | undefined,
    expected: { revision: number; attempt: number; resultVersion: number }
  ) => {
    const qs = `?expectedRevision=${expected.revision}&expectedAttempt=${expected.attempt}&expectedResultVersion=${expected.resultVersion}`
    return http.post(`/reports/${id}/reviews${qs}`, { decision, comment })
  }
}
