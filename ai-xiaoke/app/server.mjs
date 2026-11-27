/**
 * 生产/容器用独立 LLM 服务（不依赖 Vite configureServer）。
 * 用法：node server.mjs   或  npm run serve
 */
import http from 'node:http'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { createLlmMiddleware } from './llm-proxy.js'

const __dirname = path.dirname(fileURLToPath(import.meta.url))

function loadEnvFile(file) {
  if (!fs.existsSync(file)) return
  const text = fs.readFileSync(file, 'utf8')
  for (const line of text.split(/\r?\n/)) {
    const s = line.trim()
    if (!s || s.startsWith('#')) continue
    const i = s.indexOf('=')
    if (i < 0) continue
    const key = s.slice(0, i).trim()
    let val = s.slice(i + 1).trim()
    if ((val.startsWith('"') && val.endsWith('"')) || (val.startsWith("'") && val.endsWith("'"))) {
      val = val.slice(1, -1)
    }
    if (process.env[key] == null) process.env[key] = val
  }
}

loadEnvFile(path.join(__dirname, '.env'))
loadEnvFile(path.join(__dirname, '.env.local'))

const port = Number(process.env.PORT || process.env.XIAOKE_PORT || 5190)
const host = process.env.HOST || '0.0.0.0'
const middleware = createLlmMiddleware()

const server = http.createServer((req, res) => {
  middleware(req, res, () => {
    res.statusCode = 404
    res.setHeader('Content-Type', 'application/json;charset=utf-8')
    res.end(JSON.stringify({ error: 'not found', path: req.url }))
  })
})

server.listen(port, host, () => {
  const backend = (process.env.SMART_ENTRY_BACKEND || 'http://127.0.0.1:48181').replace(/\/$/, '')
  console.log(`[ai-xiaoke] llm server http://${host}:${port}`)
  console.log(`[ai-xiaoke] SMART_ENTRY_BACKEND=${backend}`)
  console.log(`[ai-xiaoke] LLM configured=${Boolean((process.env.LLM_API_KEY || '').trim())}`)
})
