import { http } from '@/shared/api/http'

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

export interface TaskRecord {
  id: number
  action: string
  operatorName: string
  result?: string
  note?: string
  occurredAt: string
}

export interface TaskDetail { task: TaskView; records: TaskRecord[] }

export interface ResidentBatchResult {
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

export interface PageResult<T> { items: T[]; page: number; size: number; total: number }

export const careTasksApi = {
  list: (params: { status?: string; date?: string; residentId?: number; assigneeId?: number; page?: number; size?: number }) =>
    http.get<PageResult<TaskView>>('/care-tasks', params),
  detail: (id: number) => http.get<TaskDetail>(`/care-tasks/${id}`),
  batch: (planId: number, fromDate: string, toDate: string) =>
    http.post<BatchResponse>('/care-tasks/batches', { planId, fromDate, toDate }),
  start: (id: number) => http.post<TaskView>(`/care-tasks/${id}/start`),
  complete: (id: number, result: string, note?: string) => http.post<TaskView>(`/care-tasks/${id}/complete`, { result, note }),
  cancel: (id: number, reason?: string) => http.post<TaskView>(`/care-tasks/${id}/cancel`, { reason }),
  reopen: (id: number) => http.post<TaskView>(`/care-tasks/${id}/reopen`),
  reassign: (id: number, assigneeId: number) => http.post<TaskView>(`/care-tasks/${id}/reassign`, { assigneeId }),
  correction: (id: number, result?: string, note?: string) =>
    http.post(`/care-tasks/${id}/record-corrections`, { result, note })
}
