import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, request } from '../../src/shared/api/http'

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' }
  })
}

afterEach(() => {
  vi.unstubAllGlobals()
  document.cookie = 'XSRF-TOKEN=; Max-Age=0; path=/'
})

describe('HTTP 请求包装', () => {
  it('解包 data 信封并拼接查询参数，跳过空值', async () => {
    const fetchMock = vi.fn(async () => jsonResponse({ data: { id: 3 }, requestId: 'r1' }))
    vi.stubGlobal('fetch', fetchMock)

    const result = await request<{ id: number }>('/residents', {
      query: { page: 2, keyword: '', status: null, active: true }
    })

    expect(result).toEqual({ id: 3 })
    const [url, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit]
    expect(url).toBe('/api/v1/residents?page=2&active=true')
    expect(init.cache).toBe('no-store')
    expect(init.credentials).toBe('same-origin')
  })

  it('写请求自动带 CSRF 头', async () => {
    document.cookie = 'XSRF-TOKEN=token-abc'
    const fetchMock = vi.fn(async () => jsonResponse({ data: { ok: true } }))
    vi.stubGlobal('fetch', fetchMock)

    await request('/care-tasks/1/complete', { method: 'POST', body: { note: '已执行' } })

    const [, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit]
    const headers = init.headers as Record<string, string>
    expect(headers['X-XSRF-TOKEN']).toBe('token-abc')
    expect(headers['Content-Type']).toBe('application/json')
    expect(init.body).toBe(JSON.stringify({ note: '已执行' }))
  })

  it('204 返回 undefined，不尝试解析空响应', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => new Response(null, { status: 204 }))
    )
    await expect(request('/auth/logout', { method: 'POST' })).resolves.toBeUndefined()
  })

  it('业务错误转成带 code、status、retryable 的 ApiError', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () =>
        jsonResponse(
          { error: { code: 'FORBIDDEN', message: '无权访问该老人档案', retryable: false }, requestId: 'req-9' },
          403
        )
      )
    )

    const error = await request('/residents/9').catch((e: unknown) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ code: 'FORBIDDEN', status: 403, requestId: 'req-9', message: '无权访问该老人档案' })
  })

  it('网络异常统一提示可重试', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => {
        throw new TypeError('Failed to fetch')
      })
    )

    const error = await request('/residents').catch((e: unknown) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ code: 'NETWORK_ERROR', retryable: true, status: 0 })
  })

  it('非 JSON 响应提示格式异常，而不是抛 SyntaxError', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => new Response('<html>502</html>', { status: 502 }))
    )
    const error = await request('/residents').catch((e: unknown) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe('BAD_RESPONSE')
  })
})
