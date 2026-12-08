import { fileURLToPath } from 'node:url'
import { defineConfig, loadEnv } from 'vite'
import base from './vite.config.ts'
import { demoGateway } from './demo/gateway.mjs'

export default defineConfig(({ command, mode }) => {
  if (command !== 'serve' || mode !== 'demo') throw new Error('演示配置仅用于 npm run demo')
  const root = fileURLToPath(new URL('../', import.meta.url))
  const { INTERNAL_CALL_SECRET: secret } = loadEnv(mode, root, 'INTERNAL_CALL_SECRET')
  if (!secret?.trim()) throw new Error('请先在仓库根目录的 .env 中设置 INTERNAL_CALL_SECRET')
  return {
    ...base,
    plugins: [...base.plugins, {
      name: 'local-ai-demo',
      configureServer(server) { server.middlewares.use(demoGateway(secret)) }
    }],
    server: {
      host: '127.0.0.1',
      port: 5173,
      strictPort: true,
      cors: false,
      open: '/demo'
    }
  }
})
