import { http } from '@/shared/api/http'

export interface Overview {
  scope: 'ALL' | 'ASSIGNED' | 'SYSTEM'
  dataAsOf: string
  totalResidents: number
  activeResidents: number
  totalBeds: number
  occupiedBeds: number
  freeBeds: number
  todayTotalTasks: number
  todayPendingTasks: number
  todayInProgressTasks: number
  todayCompletedTasks: number
  todayCancelledTasks: number
  caregiversCount: number
}

export interface TrendPoint {
  date: string
  total: number
  completed: number
}
export interface BedUsage {
  buildingId: number
  buildingName: string
  total: number
  occupied: number
}
export interface Charts {
  taskTrend: TrendPoint[]
  bedUsage: BedUsage[]
}

export const dashboardApi = {
  overview: () => http.get<Overview>('/dashboard/overview'),
  charts: (days = 14) => http.get<Charts>('/dashboard/charts', { days })
}
