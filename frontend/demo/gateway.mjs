import { readFileSync } from 'node:fs'
import { request } from 'node:http'

const accounts = new Map(JSON.parse(readFileSync(new URL('../src/demo/accounts.json', import.meta.url), 'utf8'))
  .map((account) => [account.username, account]))

function fail(res, code, message) {
  res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' })
  res.end(JSON.stringify({ code, message }))
}

// 只模拟本地演示身份。不要用它替代正式网关。
export function demoGateway(secret, upstreamPort = 8103) {
  return (req, res, next) => {
    const raw = req.url ?? ''
    if (!raw.startsWith('/api/')) return next()
    const parsed = /^\/api\/demo\/([a-z0-9]+)\/chat(\/memory)?(\?[^#]*)?$/.exec(raw)
    if (!parsed) return fail(res, 404, '本地演示仅支持 AI 对话')
    const [, username, memory, query = ''] = parsed
    const account = accounts.get(username)
    if (!account) return fail(res, 404, '没有这个演示账号')
    const host = req.headers.host ?? ''
    if (req.socket.remoteAddress !== '127.0.0.1' || !/^127\.0\.0\.1:\d+$/.test(host)
        || req.headers.origin !== `http://${host}`) {
      return fail(res, 403, '演示请求必须来自同一个本地页面')
    }
    if (req.method !== (memory ? 'DELETE' : 'POST')) return fail(res, 405, '不支持此操作')
    if (!memory && (query || !/^application\/json(?:\s*;|$)/i.test(req.headers['content-type'] ?? ''))) {
      return fail(res, 400, '对话请求必须使用 JSON')
    }

    // 只发送固定身份及必要的协议头，不透传浏览器发来的凭据/身份头。
    const headers = {
      'X-Internal-Token': secret,
      'X-Authenticated-User-Id': String(account.userId),
      'X-Authenticated-Role-Id': String(account.roleId),
      ...(account.merchantId ? { 'X-Authenticated-Merchant-Id': String(account.merchantId) } : {}),
      ...(!memory ? { 'Content-Type': 'application/json', Accept: 'text/event-stream, application/json' } : {}),
      ...(req.headers['content-length'] ? { 'Content-Length': req.headers['content-length'] } : {})
    }
    const upstream = request({
      hostname: '127.0.0.1',
      port: upstreamPort,
      method: req.method,
      path: memory ? `/api/ai/chat/memory${query}` : '/api/ai/chat',
      headers
    }, (reply) => {
      res.writeHead(reply.statusCode ?? 502, {
        'Content-Type': reply.headers['content-type'] ?? 'application/json',
        'Cache-Control': 'no-store'
      })
      res.flushHeaders()
      reply.on('error', () => res.destroy())
      reply.pipe(res)
    })
    upstream.setTimeout(330_000, () => upstream.destroy())
    upstream.on('error', () => {
      if (res.destroyed) return
      if (res.headersSent) res.destroy()
      else fail(res, 502, '连接本地 AI 后端失败，请确认 ai-service 已启动')
    })
    res.on('close', () => {
      if (!res.writableFinished) upstream.destroy()
    })
    req.pipe(upstream)
  }
}
