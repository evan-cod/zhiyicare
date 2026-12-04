import { describe, expect, it } from 'vitest'
import { statusOf, taskStatus, residentStatus, reviewStatus } from '../../src/shared/constants/status'

describe('状态元数据', () => {
  it('已知状态返回约定的文案与色调', () => {
    expect(statusOf(taskStatus, 'COMPLETED')).toEqual({ label: '已完成', tone: 'jade' })
    expect(statusOf(taskStatus, 'IN_PROGRESS').tone).toBe('amber')
    expect(statusOf(reviewStatus, 'REJECTED').tone).toBe('coral')
  })

  it('未知枚举原样显示，不吞成「未知」', () => {
    expect(statusOf(residentStatus, 'PENDING_TRANSFER')).toEqual({
      label: 'PENDING_TRANSFER',
      tone: 'neutral'
    })
  })

  it('空值与缺省值统一显示为占位符', () => {
    expect(statusOf(taskStatus, '').label).toBe('—')
    expect(statusOf(taskStatus, null).label).toBe('—')
    expect(statusOf(taskStatus, undefined).label).toBe('—')
  })
})
