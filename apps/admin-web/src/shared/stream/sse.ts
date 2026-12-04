/**
 * SSE 读取器。
 *
 * 用 fetch + ReadableStream 而非 EventSource：需要 POST、需要带 CSRF 头与 Cookie。
 * 自行处理 UTF-8 分块边界与事件帧边界，避免半个汉字或多行 data 被切断。
 */

export interface SseEvent {
  event: string
  data: any
}

export interface StreamOptions {
  url: string
  body: unknown
  headers?: Record<string, string>
  onEvent: (event: SseEvent) => void
  signal?: AbortSignal
}

export async function streamSse({ url, body, headers = {}, onEvent, signal }: StreamOptions): Promise<void> {
  const response = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream', ...headers },
    credentials: 'same-origin',
    cache: 'no-store',
    body: JSON.stringify(body),
    signal
  })

  if (response.status === 409) {
    const payload = await response.json().catch(() => null)
    throw new Error(payload?.error?.message ?? '该会话还有一条回答正在生成')
  }
  if (!response.ok || !response.body) {
    const payload = await response.json().catch(() => null)
    throw new Error(payload?.error?.message ?? `请求失败（${response.status}）`)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })

    // 帧以空行分隔；末尾不完整部分留到下一轮
    let boundary = buffer.indexOf('\n\n')
    while (boundary >= 0) {
      const raw = buffer.slice(0, boundary)
      buffer = buffer.slice(boundary + 2)
      const parsed = parseFrame(raw)
      if (parsed) onEvent(parsed)
      boundary = buffer.indexOf('\n\n')
    }
  }
  // 处理没有以空行结尾的最后一帧
  const tail = parseFrame(buffer)
  if (tail) onEvent(tail)
}

function parseFrame(raw: string): SseEvent | null {
  let event = 'message'
  const dataLines: string[] = []
  for (const line of raw.split('\n')) {
    if (line.startsWith(':')) continue
    if (line.startsWith('event:')) event = line.slice(6).trim()
    else if (line.startsWith('data:')) dataLines.push(line.slice(5).trim())
  }
  if (!dataLines.length) return null
  const text = dataLines.join('\n')
  try {
    return { event, data: JSON.parse(text) }
  } catch {
    return { event, data: text }
  }
}
