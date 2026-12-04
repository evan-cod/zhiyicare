# shared/stream

| 文件 | 职责 |
| --- | --- |
| `sse.ts` | 用 `fetch` + `ReadableStream` 读 `text/event-stream`：支持 POST、CSRF 头与 Cookie，自行处理 UTF-8 分块边界（半个汉字）、`\n\n` 帧边界、多行 `data:`、注释行与无尾空行的最后一帧；409 与其它非 2xx 转成带服务端文案的 `Error`。 |

测试见 `tests/unit/sse.test.ts`。修改解析逻辑必须同时补分块与多字节用例。
