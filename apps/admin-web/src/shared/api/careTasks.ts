import { http } from '@/shared/api/http'
import type { PageResult } from '@/shared/types'

export interface TaskView {
  id: number
  residentId: number
  residentName?: string
  careItemId: number
  careItemName?: string
  planId: number
  windowStart: string
  windowEnd: string
  assigneeId?: number
  assigneeName?: string
  status: 'PENDING' | 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED'
  version: number
}

interface TaskRecord {
  id: number
  action: string
  operatorName: string
  result?: string
  note?: string
  occurredAt: string
}

export interface TaskDetail {
  task: TaskView
  records: TaskRecord[]
}

interface ResidentBatchResult {
  residentId: number
  residentName?: string
  outcome: string
  created: number
  existing: number
  failed: number
  errorCode?: string
  message?: string
}

export interface BatchResponse {
  totalResidents: number
  totalCreated: number
  totalExisting: number
  totalFailed: number
  results: ResidentBatchResult[]
}

export const careTasksApi = {
  list: (params: {
    overdue?: boolean
    status?: string
    date?: string
    residentId?: number
    assigneeId?: number
    page?: number
    size?: number
  }) => http.get<PageResult<TaskView>>('/care-tasks', params),
  detail: (id: number) => http.get<TaskDetail>(`/care-tasks/${id}`),
  batch: (planId: number, fromDate: string, toDate: string) =>
    http.post<BatchResponse>('/care-tasks/batches', { planId, fromDate, toDate }),
  start: (id: number) => http.post<TaskView>(`/care-tasks/${id}/start`),
  complete: (id: number, result: string, note?: string) =>
    http.post<TaskView>(`/care-tasks/${id}/complete`, { result, note }),
  cancel: (id: number, reason?: string) => http.post<TaskView>(`/care-tasks/${id}/cancel`, { reason }),
  reopen: (id: number) => http.post<TaskView>(`/care-tasks/${id}/reopen`),
  correct: (id: number, result: string, note: string) =>
    http.post(`/care-tasks/${id}/record-corrections`, { result, note }),
  reassign: (id: number, assigneeId: number) => http.post<TaskView>(`/care-tasks/${id}/reassign`, { assigneeId })
}
