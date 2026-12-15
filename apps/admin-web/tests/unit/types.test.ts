import { afterEach, describe, expect, it, vi } from 'vitest'
import { todayIso } from '../../src/shared/types'

describe('机构日期', () => {
  afterEach(() => vi.useRealTimers())
  it.each([
    ['2026-12-15T15:59:59.999Z', '2026-12-15'],
    ['2026-12-15T16:00:00.000Z', '2026-12-16']
  ])('把 %s 转换为上海机构日期', (instant, expected) => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date(instant))
    expect(todayIso()).toBe(expected)
  })
})
