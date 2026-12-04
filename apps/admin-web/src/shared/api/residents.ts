import { http } from '@/shared/api/http'
import type { PageResult } from '@/shared/types'

export interface CaregiverAssignment {
  caregiverId: number
  caregiverName: string
  startDate: string
}

export interface Resident {
  id: number
  residentNo: string
  name: string
  gender: 'MALE' | 'FEMALE' | 'OTHER'
  birthDate?: string
  idCardMasked?: string
  phone?: string
  contactName?: string
  contactPhone?: string
  contactRelation?: string
  careLevel?: 'HIGH' | 'MEDIUM' | 'LOW' | ''
  healthNotes?: string
  allergyNotes?: string
  status: 'ACTIVE' | 'LEFT' | 'ARCHIVED'
  version?: number
  caregivers: CaregiverAssignment[]
}

export interface Caregiver {
  id: number
  displayName: string
  username: string
}

export interface Admission {
  id: number
  residentId: number
  residentName?: string
  bedId?: number
  bedLabel?: string
  admitAt: string
  dischargeAt?: string
  status: 'ACTIVE' | 'DISCHARGED'
  note?: string
}

export const residentsApi = {
  list: (params: { keyword?: string; status?: string; page?: number; size?: number }) =>
    http.get<PageResult<Resident>>('/residents', params),
  get: (id: number) => http.get<Resident>(`/residents/${id}`),
  create: (body: Record<string, unknown>) => http.post<Resident>('/residents', body),
  update: (id: number, body: Record<string, unknown>) => http.patch<Resident>(`/residents/${id}`, body),
  assign: (id: number, caregiverId: number, startDate?: string) =>
    http.post(`/residents/${id}/assignments`, { caregiverId, startDate }),
  unassign: (id: number, caregiverId: number) => http.del(`/residents/${id}/assignments/${caregiverId}`),
  caregivers: () => http.get<Caregiver[]>('/users', { role: 'CAREGIVER' }),
  admissionHistory: (id: number) => http.get<Admission[]>(`/residents/${id}/admissions`),
  currentAdmission: (id: number) => http.get<Admission | null>(`/residents/${id}/admission`)
}
