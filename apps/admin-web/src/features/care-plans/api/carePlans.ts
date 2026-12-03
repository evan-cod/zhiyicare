import { http } from '@/shared/api/http'

export interface CareItem { id: number; code: string; name: string; description?: string; status: string }

export interface PlanItem {
  id?: number
  careItemId: number
  careItemName?: string
  frequency: string
  timeSlots: string
  startDate?: string
  endDate?: string
  assigneeId?: number | null
  assigneeName?: string
  note?: string
}

export interface CarePlan {
  id: number
  residentId: number
  residentName?: string
  versionNo: number
  status: 'DRAFT' | 'ACTIVE' | 'ARCHIVED'
  startDate: string
  endDate?: string
  note?: string
  createdAt?: string
  version?: number
  items: PlanItem[]
}

export const carePlansApi = {
  items: () => http.get<CareItem[]>('/care-items', { onlyEnabled: true }),
  createItem: (body: { code: string; name: string; description?: string }) => http.post('/care-items', body),
  byResident: (residentId: number) => http.get<CarePlan[]>(`/residents/${residentId}/care-plans`),
  get: (id: number) => http.get<CarePlan>(`/care-plans/${id}`),
  create: (body: Record<string, unknown>) => http.post<{ id: number }>('/care-plans', body),
  updateDraft: (id: number, body: Record<string, unknown>) => http.patch(`/care-plans/${id}`, body),
  publish: (id: number) => http.post(`/care-plans/${id}/publish`),
  archive: (id: number) => http.post(`/care-plans/${id}/archive`)
}
