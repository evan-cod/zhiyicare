/**
 * 统一 HTTP 客户端：
 * - 同源 /api/v1，携带 Cookie（服务端会话）。
 * - 改状态请求自动附带 X-XSRF-TOKEN（值来自 XSRF-TOKEN Cookie）。
 * - 错误统一转换为 ApiError，页面可直接展示 message。
 */

export class ApiError extends Error {
  constructor(
    public code: string,
    message: string,
    public status: number,
    public retryable = false,
    public requestId?: string
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

export function readCookie(name: string): string | null {
  const match = document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)'))
  return match ? decodeURIComponent(match[1]) : null
}

let csrfReady: Promise<void> | null = null

/** 首次写入前确保已从服务端取得 CSRF Cookie。 */
export async function ensureCsrf(): Promise<void> {
  if (readCookie('XSRF-TOKEN')) return
  if (!csrfReady) {
    csrfReady = fetch('/api/v1/auth/csrf', { credentials: 'same-origin', cache: 'no-store' })
      .then(() => undefined)
      .catch(() => undefined)
      .finally(() => {
        csrfReady = null
      })
  }
  return csrfReady
}

/** 供 SSE 等自行发起的请求复用同一份 CSRF 头。 */
export function csrfHeaders(): Record<string, string> {
  const token = readCookie('XSRF-TOKEN')
  return token ? { 'X-XSRF-TOKEN': token } : {}
}

/** 把非 2xx 响应转换成带业务错误码的 ApiError。 */
export async function toApiError(response: Response, fallback: string): Promise<ApiError> {
  const payload = await response.json().catch(() => null)
  return new ApiError(
    payload?.error?.code ?? 'UNKNOWN',
    payload?.error?.message ?? `${fallback}（${response.status}）`,
    response.status,
    Boolean(payload?.error?.retryable),
    payload?.requestId
  )
}

interface RequestOptions {
  method?: string
  body?: unknown
  query?: Record<string, string | number | boolean | undefined | null>
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const method = (options.method ?? 'GET').toUpperCase()
  const mutating = !['GET', 'HEAD', 'OPTIONS'].includes(method)
  if (mutating) await ensureCsrf()

  let url = '/api/v1' + path
  if (options.query) {
    const params = new URLSearchParams()
    Object.entries(options.query).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') params.append(k, String(v))
    })
    const qs = params.toString()
    if (qs) url += '?' + qs
  }

  const headers: Record<string, string> = { Accept: 'application/json' }
  if (options.body !== undefined) headers['Content-Type'] = 'application/json'
  if (mutating) Object.assign(headers, csrfHeaders())

  let response: Response
  try {
    response = await fetch(url, {
      method,
      headers,
      credentials: 'same-origin',
      // API 不使用浏览器缓存，包括旧代理配置留下的永久重定向。
      cache: 'no-store',
      body: options.body === undefined ? undefined : JSON.stringify(options.body)
    })
  } catch {
    throw new ApiError('NETWORK_ERROR', '网络连接失败，请检查网络后重试', 0, true)
  }

  if (response.status === 204) return undefined as T

  const text = await response.text()
  let payload: any = null
  if (text) {
    try {
      payload = JSON.parse(text)
    } catch {
      throw new ApiError('BAD_RESPONSE', '服务响应格式异常', response.status)
    }
  }

  if (!response.ok) {
    const err = payload?.error
    throw new ApiError(
      err?.code ?? 'UNKNOWN',
      err?.message ?? `请求失败（${response.status}）`,
      response.status,
      Boolean(err?.retryable),
      payload?.requestId
    )
  }
  return (payload?.data ?? payload) as T
}

/** multipart 上传：与 JSON 请求共用 CSRF 与错误归一化。 */
export async function upload<T>(path: string, form: FormData): Promise<T> {
  await ensureCsrf()
  let response: Response
  try {
    response = await fetch('/api/v1' + path, {
      method: 'POST',
      body: form,
      credentials: 'same-origin',
      cache: 'no-store',
      headers: csrfHeaders()
    })
  } catch {
    throw new ApiError('NETWORK_ERROR', '网络连接失败，请检查网络后重试', 0, true)
  }
  if (!response.ok) throw await toApiError(response, '上传失败')
  const payload = await response.json().catch(() => null)
  return (payload?.data ?? payload) as T
}

export const http = {
  get: <T>(path: string, query?: RequestOptions['query']) => request<T>(path, { query }),
  post: <T>(path: string, body?: unknown) => request<T>(path, { method: 'POST', body: body ?? {} }),
  patch: <T>(path: string, body?: unknown) => request<T>(path, { method: 'PATCH', body: body ?? {} }),
  del: <T>(path: string) => request<T>(path, { method: 'DELETE' }),
  upload
}
