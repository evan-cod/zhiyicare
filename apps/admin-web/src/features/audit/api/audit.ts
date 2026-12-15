import { http } from '@/shared/api/http'
import type { PageResult } from '@/shared/types'
export interface AuditEvent {
  id: string
  objectId?: string
  actorId?: string
  objectType: string
  action: string
  result: string
  traceId?: string
  createdAt: string
  detail?: { fromVersion?: number; toVersion?: number; fromStatus?: string; toStatus?: string }
}
interface AuditQuery {
  action: string
  result: string
  start: string
  end: string
  actorId: string
  objectId: string
}
export function readEvents(query: AuditQuery, page: number) {
  return http.get<PageResult<AuditEvent>>('/audit-events', {
    action: query.action,
    result: query.result,
    actorId: query.actorId,
    objectId: query.objectId,
    from: query.start ? `${query.start}T00:00:00+08:00` : undefined,
    to: query.end ? `${query.end}T23:59:59.999+08:00` : undefined,
    page,
    size: 15
  })
}
