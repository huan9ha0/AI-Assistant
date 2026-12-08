import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { once } from 'node:events'
import { test } from 'node:test'
import { demoGateway } from '../demo/gateway.mjs'

async function listen(server, t) {
  server.listen(0, '127.0.0.1')
  await once(server, 'listening')
  t.after(() => new Promise((resolve) => server.close(resolve)))
  return server.address().port
}

test('四个角色使用服务端固定身份，只转发同源 AI 对话', async (t) => {
  const received = []
  const upstream = createServer(async (req, res) => {
    let body = ''
    for await (const chunk of req) body += chunk
    received.push({ body, headers: req.headers, path: req.url, method: req.method })
    res.writeHead(200, { 'Content-Type': 'text/event-stream' })
    res.end('event: done\ndata: {}\n\n')
  })
  const port = await listen(upstream, t)
  const gateway = demoGateway('local-test-token', port)
  const server = createServer((req, res) => gateway(req, res, () => res.writeHead(200).end('page')))
  const origin = `http://127.0.0.1:${await listen(server, t)}`
  const verified = [
    ['admin', '1', '1', undefined],
    ['purchase01', '2', '2', undefined],
    ['sales01', '3', '3', undefined],
    ['merchant01', '4', '4', '1']
  ]
  assert.equal(await (await fetch(origin + '/demo')).text(), 'page')
  for (const [username, user, role, merchant] of verified) {
    const send = await fetch(`${origin}/api/demo/${username}/chat`, {
      method: 'POST',
      headers: {
        Origin: origin, 'Content-Type': 'application/json',
        'X-Authenticated-Role-Id': '99', 'X-Authenticated-Merchant-Id': '99',
        'X-Internal-Token': 'client-token', Authorization: 'Bearer client-token'
      },
      body: '{"message":"库存","action":"MESSAGE"}'
    })
    assert.equal(send.status, 200)
    assert.equal(send.headers.get('content-type'), 'text/event-stream')
    assert.match(await send.text(), /event: done/)
    const latest = received.at(-1)
    assert.equal(latest.method, 'POST')
    assert.equal(latest.path, '/api/ai/chat')
    assert.equal(JSON.parse(latest.body).message, '库存')
    assert.equal(latest.headers['x-internal-token'], 'local-test-token')
    assert.equal(latest.headers['x-authenticated-user-id'], user)
    assert.equal(latest.headers['x-authenticated-role-id'], role)
    assert.equal(latest.headers['x-authenticated-merchant-id'], merchant)
    assert.equal(latest.headers.authorization, undefined)
  }
  const memory = await fetch(origin + '/api/demo/merchant01/chat/memory?conversationId=one', {
    method: 'DELETE', headers: { Origin: origin }
  })
  assert.equal(memory.status, 200)
  await memory.text()
  assert.equal(received.at(-1).path, '/api/ai/chat/memory?conversationId=one')
  assert.equal(received.at(-1).method, 'DELETE')

  for (const [path, init, status] of [
    ['/api/demo/admin/chat', { method: 'POST' }, 403],
    ['/api/demo/admin/chat', { method: 'POST', headers: { Origin: 'https://example.test' } }, 403],
    ['/api/demo/admin/chat', { headers: { Origin: origin } }, 405],
    ['/api/demo/unknown/chat', { method: 'POST', headers: { Origin: origin } }, 404],
    ['/api/ai/diagnostics', { method: 'POST', headers: { Origin: origin } }, 404],
    ['/api/auth/login', { method: 'POST', headers: { Origin: origin } }, 404]
  ]) {
    const response = await fetch(origin + path, init)
    assert.equal(response.status, status)
    assert.ok(!(await response.text()).includes('local-test-token'))
  }
  assert.equal(received.length, 5)
})
