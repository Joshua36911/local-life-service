// AI 客服接口
import request from '@/utils/request'

// AI 对话（非流式，兜底）
export const aiChat = (data) => request.post('/ai/chat', data)

// AI 流式对话（SSE 打字机效果）
// axios 有 10s 超时且会等完整响应，SSE 必须用原生 fetch 逐块读
export const aiChatStream = async (data, onChunk) => {
  const res = await fetch('/api/ai/chat/stream', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(data)
  })
  if (!res.ok || !res.body) {
    throw new Error(`stream failed: ${res.status}`)
  }
  const reader = res.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    // 按行解析 SSE 格式：data: {json}\n\n
    let idx
    while ((idx = buffer.indexOf('\n')) >= 0) {
      const line = buffer.slice(0, idx).trim()
      buffer = buffer.slice(idx + 1)
      if (line.startsWith('data:')) {
        const payload = line.slice(5).trim()
        if (payload) onChunk(payload)
      }
    }
  }
}

// AI 服务健康检查
export const aiHealth = () => request.get('/ai/health')
