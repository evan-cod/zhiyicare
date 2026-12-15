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
  overdueTasks?: number
  pendingReviews?: number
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

export interface SystemOverview {
  activeUsers: number
  enabledBeds: number
  buildings: number
  publishedDocuments: number
  dataAsOf: string
}
export const dashboardApi = {
  system: () => http.get<SystemOverview>('/dashboard/system'),
  overview: () => http.get<Overview>('/dashboard/overview'),
  charts: (days = 14) => http.get<Charts>('/dashboard/charts', { days })
}
