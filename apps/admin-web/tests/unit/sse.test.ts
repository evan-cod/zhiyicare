import { afterEach, describe, expect, it, vi } from 'vitest'
import { streamSse, type SseEvent } from '../../src/shared/stream/sse'

/** 用给定的字节分片构造一个 text/event-stream 响应。 */
function streamResponse(chunks: Uint8Array[], status = 200) {
  return new Response(
    new ReadableStream<Uint8Array>({
      start(controller) {
        for (const chunk of chunks) controller.enqueue(chunk)
        controller.close()
      }
    }),
    { status, headers: { 'Content-Type': 'text/event-stream' } }
  )
}

function bytes(text: string) {
  return new TextEncoder().encode(text)
}

afterEach(() => {
  vi.unstubAllGlobals()
})

async function run(chunks: Uint8Array[], status = 200) {
  vi.stubGlobal(
    'fetch',
    vi.fn(async () => streamResponse(chunks, status))
  )
  const events: SseEvent[] = []
  await streamSse({ url: '/api/v1/ai/x', body: {}, onEvent: (e) => events.push(e) })
  return events
}

describe('SSE 帧解析', () => {
  it('解析 event + JSON data，并按顺序派发', async () => {
    const events = await run([
      bytes('event: stage\ndata: {"label":"检索文档"}\n\n'),
      bytes('event: delta\ndata: {"text":"你好"}\n\n')
    ])
    expect(events).toEqual([
      { event: 'stage', data: { label: '检索文档' } },
      { event: 'delta', data: { text: '你好' } }
    ])
  })

  it('跨分片的半个汉字不会被截断成乱码', async () => {
    const full = bytes('event: delta\ndata: {"text":"护理计划"}\n\n')
    // 在第三个字节（第一个汉字内部）切开
    const cut = 20
    const events = await run([full.slice(0, cut), full.slice(cut)])
    expect(events).toHaveLength(1)
    expect(events[0].data.text).toBe('护理计划')
  })

  it('多行 data 按规范用换行拼接，无法解析为 JSON 时回落为字符串', async () => {
    const events = await run([bytes('event: note\ndata: 第一行\ndata: 第二行\n\n')])
    expect(events).toEqual([{ event: 'note', data: '第一行\n第二行' }])
  })

  it('同一分片内的多个事件全部派发，注释行被忽略', async () => {
    const events = await run([
      bytes(': keep-alive\nevent: delta\ndata: {"text":"a"}\n\nevent: delta\ndata: {"text":"b"}\n\n')
    ])
    expect(events.map((e) => e.data.text)).toEqual(['a', 'b'])
  })

  it('没有以空行结尾的最后一帧也会派发', async () => {
    const events = await run([bytes('event: done\ndata: {"messageId":7}')])
    expect(events).toEqual([{ event: 'done', data: { messageId: 7 } }])
  })

  it('409 表示该会话正在生成，抛出服务端文案', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        async () =>
          new Response(JSON.stringify({ error: { message: '该会话还有一条回答正在生成' } }), {
            status: 409,
            headers: { 'Content-Type': 'application/json' }
          })
      )
    )
    await expect(streamSse({ url: '/api/v1/ai/x', body: {}, onEvent: () => {} })).rejects.toThrow(
      '该会话还有一条回答正在生成'
    )
  })

  it('其他非 2xx 响应回落到带状态码的通用提示', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => new Response('', { status: 502 }))
    )
    await expect(streamSse({ url: '/api/v1/ai/x', body: {}, onEvent: () => {} })).rejects.toThrow('请求失败（502）')
  })
})
