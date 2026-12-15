export interface PageResult<T> {
  items: T[]
  page: number
  size: number
  total: number
}

/** 统一的日期/时间展示：后端返回 ISO 字符串。 */
export function formatDateTime(value?: string | null): string {
  return value ? value.replace('T', ' ').slice(0, 16) : '—'
}

export function formatTime(value?: string | null): string {
  if (!value) return '—'
  const t = value.includes('T') ? value.slice(11, 16) : value.slice(0, 5)
  return t
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 KB'
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

export const todayIso = (): string => {
  const parts = new Intl.DateTimeFormat('en', {
    timeZone: 'Asia/Shanghai',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit'
  }).formatToParts(new Date())
  const value = Object.fromEntries(parts.map(({ type, value }) => [type, value]))
  return `${value.year}-${value.month}-${value.day}`
}
