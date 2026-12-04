export interface CareTaskListQuery {
  date: string
  status: string
  page: number
}

export interface CareTaskRequestSnapshot {
  id: number
  date: string
  status?: string
  page: number
}

/**
 * 任务列表只允许最新的、且仍匹配当前日期／状态／页码的请求更新界面。
 * 筛选变更和请求乱序同时处理，避免迟到响应覆盖新列表或提前结束加载态。
 */
export function createCareTaskRequestGuard() {
  let latestRequest = 0

  function capture(query: CareTaskListQuery): CareTaskRequestSnapshot {
    return {
      id: ++latestRequest,
      date: query.date,
      status: query.status || undefined,
      page: query.page
    }
  }

  function isCurrent(snapshot: CareTaskRequestSnapshot, query: CareTaskListQuery): boolean {
    return (
      snapshot.id === latestRequest &&
      snapshot.date === query.date &&
      snapshot.status === (query.status || undefined) &&
      snapshot.page === query.page
    )
  }

  function invalidate() {
    latestRequest += 1
  }

  return { capture, isCurrent, invalidate }
}
