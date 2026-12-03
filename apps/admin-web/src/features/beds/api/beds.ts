import { http } from '@/shared/api/http'

export interface Occupancy { residentId: number | null; residentName: string | null; residentNo: string | null }
export interface Bed { id: number; bedNo: string; status: 'ENABLED' | 'DISABLED'; occupancy: Occupancy | null }
export interface Room { id: number; name: string; roomNo: string; roomType: string; beds: Bed[] }
export interface Floor { id: number; name: string; floorNo: number; rooms: Room[] }
export interface Building { buildingId: number; buildingName: string; floors: Floor[] }

export interface StructureBed { id: number; bedNo: string; status: 'ENABLED' | 'DISABLED' }
export interface StructureRoom { id: number; name: string; roomNo: string; roomType: string; beds: StructureBed[] }
export interface StructureFloor { id: number; name: string; floorNo: number; rooms: StructureRoom[] }
export interface StructureBuilding { buildingId: number; buildingName: string; floors: StructureFloor[] }

export interface BedOption { id: number; label: string }
export interface Admission {
  id: number; residentId: number; residentName?: string; bedId?: number; bedLabel?: string
  admitAt: string; dischargeAt?: string; status: 'ACTIVE' | 'DISCHARGED'
}

export const bedsApi = {
  layout: () => http.get<Building[]>('/bed-layout'),
  structure: () => http.get<StructureBuilding[]>('/bed-structure'),
  available: () => http.get<{ items: BedOption[] }>('/beds/available'),
  createBuilding: (body: { name: string; code: string; sortOrder?: number }) => http.post('/buildings', body),
  createFloor: (body: { buildingId: number; name: string; floorNo: number }) => http.post('/floors', body),
  createRoom: (body: { floorId: number; name: string; roomNo: string; roomType: string }) => http.post('/rooms', body),
  createBed: (body: { roomId: number; bedNo: string }) => http.post('/beds', body),
  setBedStatus: (id: number, status: 'ENABLED' | 'DISABLED') => http.patch(`/beds/${id}`, { status }),
  admit: (residentId: number, bedId: number, note?: string) => http.post<{ id: number }>('/admissions', { residentId, bedId, note }),
  transfer: (admissionId: number, bedId: number, reason?: string) => http.post(`/admissions/${admissionId}/transfer`, { bedId, reason }),
  discharge: (admissionId: number, note?: string) => http.post(`/admissions/${admissionId}/discharge`, { note }),
  currentAdmission: (residentId: number) => http.get<Admission | null>(`/residents/${residentId}/admission`)
}
