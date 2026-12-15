import { describe, expect, it, vi } from 'vitest'
import { http } from '@/shared/api/http'
import { readEvents } from '@/features/audit/api/audit'
import { getNavItems } from '@/router/navigation'
vi.mock('@/shared/api/http', () => ({ http: { get: vi.fn() } }))
describe('操作记录', () => {
  it('仅在具有 audit:read 时显示导航', () => {
    for (const allowed of [false, true]) {
      const items = getNavItems({
        isCaregiver: true,
        isAdmin: false,
        isSupervisor: false,
        can: (p) => allowed && p === 'audit:read'
      })
      expect(items.map((item) => item.path)).toEqual(allowed ? ['/audit'] : [])
    }
  })
  it('按上海整日查询且不丢失长整型编号', async () => {
    await readEvents(
      {
        start: '2026-12-14',
        end: '2026-12-15',
        action: 'CARE_TASK_START',
        result: 'SUCCESS',
        actorId: '99999999999999999',
        objectId: '8'
      },
      2
    )
    expect(http.get).toHaveBeenCalledWith('/audit-events', {
      from: '2026-12-14T00:00:00+08:00',
      to: '2026-12-15T23:59:59.999+08:00',
      action: 'CARE_TASK_START',
      result: 'SUCCESS',
      actorId: '99999999999999999',
      objectId: '8',
      page: 2,
      size: 15
    })
  })
})
