import { TOKEN_KEY } from './request'

/**
 * 基于 fetch + ReadableStream 的 SSE 流式解析器
 * 相比原生 EventSource，支持 POST 请求体以及在 Authorization Header 中安全携带 JWT。
 */
export async function consumeSseStream({
  url,
  method = 'GET',
  body = null,
  signal = null,
  onMeta,
  onDelta,
  onDone,
  onError
}) {
  const token = localStorage.getItem(TOKEN_KEY)
  const headers = {
    Accept: 'text/event-stream'
  }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }
  if (body !== null) {
    headers['Content-Type'] = 'application/json'
  }

  const response = await fetch(url, {
    method,
    headers,
    body: body !== null ? JSON.stringify(body) : undefined,
    signal
  })

  if (!response.ok || !response.body) {
    const text = await response.text().catch(() => '')
    const errMsg = text || `流式连接失败 (HTTP ${response.status})`
    onError?.(errMsg)
    return
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  while (true) {
    const { done, value } = await reader.read()
    if (done) break

    buffer += decoder.decode(value, { stream: true })
    const blocks = buffer.split(/\r?\n\r?\n/)
    buffer = blocks.pop() || ''

    for (const block of blocks) {
      if (!block.trim()) continue
      let eventName = 'message'
      const dataLines = []
      for (const line of block.split(/\r?\n/)) {
        if (line.startsWith('event:')) {
          eventName = line.slice(6).trim()
        } else if (line.startsWith('data:')) {
          dataLines.push(line.slice(5).trim())
        }
      }
      const rawData = dataLines.join('\n')
      if (!rawData) continue

      let parsed = rawData
      try {
        parsed = JSON.parse(rawData)
      } catch {
        // 保持纯文本
      }

      if (eventName === 'meta') {
        onMeta?.(parsed)
      } else if (eventName === 'delta') {
        onDelta?.(typeof parsed === 'string' ? parsed : parsed.content || '')
      } else if (eventName === 'done') {
        onDone?.(parsed)
      } else if (eventName === 'error') {
        onError?.(typeof parsed === 'string' ? parsed : parsed.message || '流式研判中断')
      }
    }
  }
}
