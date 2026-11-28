/**
 * modules-api 共享 PMIS 传输优化层（供 fish / flavor / threshold 复用）
 *
 * 解决高并发下请求过多导致失败率高的问题：
 * 1. 全局并发限流（Semaphore）：限制同时打到 PMIS 的 HTTP 连接数，避免把上游连接池打爆
 * 2. 只读查询单飞合并（Single-Flight）：相同 SQL 并发请求合并为 1 次上游调用
 * 3. 短时内存缓存 + 异常陈旧兜底（Stale-on-Error）：高频只读请求毫秒级命中，上游短暂抖动时返回最近成功数据
 * 4. 写操作自动清缓存：execute / saveInfo 成功后立刻失效只读缓存，保证数据一致性
 * 5. 瞬态错误轻量重试 + 熔断器（Circuit Breaker）：PMIS 不可达时快速失败，避免每个请求挂死 12s 拖垮全站
 */

const MAX_CONCURRENCY = Math.max(1, Number(process.env.PMIS_MAX_CONCURRENCY || 8))
const DEFAULT_QUERY_TTL_MS = Math.max(0, Number(process.env.PMIS_QUERY_CACHE_MS || 5000))
const STALE_FALLBACK_MS = Math.max(10000, Number(process.env.PMIS_STALE_FALLBACK_MS || 5 * 60 * 1000))
const MAX_CACHE_ENTRIES = Math.max(50, Number(process.env.PMIS_CACHE_MAX_ENTRIES || 300))
const CIRCUIT_FAILURE_THRESHOLD = Math.max(2, Number(process.env.PMIS_CIRCUIT_THRESHOLD || 3))
const CIRCUIT_COOLDOWN_MS = Math.max(3000, Number(process.env.PMIS_CIRCUIT_COOLDOWN_MS || 15000))

// 全局并发队列
let activeCount = 0
const waitQueue = []

function acquireSlot() {
  if (activeCount < MAX_CONCURRENCY) {
    activeCount += 1
    return Promise.resolve()
  }
  return new Promise(resolve => {
    waitQueue.push(resolve)
  })
}

function releaseSlot() {
  if (waitQueue.length > 0) {
    const next = waitQueue.shift()
    next()
  } else {
    activeCount = Math.max(0, activeCount - 1)
  }
}

// 熔断状态（按 baseUrl 隔离）
const circuitByBase = new Map()

function getCircuit(baseUrl) {
  let c = circuitByBase.get(baseUrl)
  if (!c) {
    c = { consecutiveFailures: 0, openUntil: 0, lastError: '' }
    circuitByBase.set(baseUrl, c)
  }
  return c
}

function isCircuitOpen(baseUrl) {
  const c = getCircuit(baseUrl)
  return c.openUntil > Date.now()
}

function recordSuccess(baseUrl) {
  const c = getCircuit(baseUrl)
  c.consecutiveFailures = 0
  c.openUntil = 0
  c.lastError = ''
}

function recordFailure(baseUrl, err) {
  const c = getCircuit(baseUrl)
  c.consecutiveFailures += 1
  c.lastError = String((err && err.message) || err || '')
  if (c.consecutiveFailures >= CIRCUIT_FAILURE_THRESHOLD) {
    c.openUntil = Date.now() + CIRCUIT_COOLDOWN_MS
  }
}

// 只读缓存 + 单飞表
const queryCache = new Map()
const inflightQueries = new Map()

// 轻量统计指标（供 /api/health 查看）
const stats = {
  totalRequests: 0,
  cacheHits: 0,
  staleFallbacks: 0,
  coalescedHits: 0,
  retries: 0,
  circuitFastFails: 0,
  upstreamErrors: 0
}

function cloneData(val) {
  if (val == null || typeof val !== 'object') return val
  try {
    return JSON.parse(JSON.stringify(val))
  } catch (_) {
    return val
  }
}

function setQueryCache(key, data) {
  if (queryCache.size >= MAX_CACHE_ENTRIES) {
    const oldestKey = queryCache.keys().next().value
    if (oldestKey !== undefined) queryCache.delete(oldestKey)
  }
  queryCache.set(key, { at: Date.now(), data })
}

function invalidateQueryCache() {
  queryCache.clear()
}

function isRetryableError(err) {
  if (!err) return false
  const msg = String(err.message || err || '')
  const code = String((err.cause && err.cause.code) || err.code || '')
  // 连接被明确拒绝或客户端主动超时取消时不重试，避免放大延迟
  if (code === 'ECONNREFUSED' || /ECONNREFUSED/i.test(msg)) return false
  if (err.name === 'AbortError' || /aborted/i.test(msg)) return false
  if (/ECONNRESET|ETIMEDOUT|EPIPE|EAI_AGAIN|socket hang up|HTTP 50[234]/i.test(msg + ' ' + code)) {
    return true
  }
  return false
}

function delay(ms) {
  return new Promise(resolve => setTimeout(resolve, ms))
}

async function rawPostJson(baseUrl, pathname, body, { timeoutMs = 12000, userAgent = 'modules-api/1.0' } = {}) {
  const url = `${String(baseUrl).replace(/\/$/, '')}/${String(pathname).replace(/^\//, '')}`
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeoutMs)
  try {
    const res = await fetch(url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'User-Agent': userAgent
      },
      body: JSON.stringify(body),
      signal: controller.signal
    })
    const text = await res.text()
    if (res.status >= 500) {
      throw new Error(`PMIS HTTP ${res.status}: ${text.slice(0, 160)}`)
    }
    let data
    try {
      data = JSON.parse(text.replace(/^\uFEFF/, '').trim() || '{}')
    } catch (e) {
      throw new Error(`PMIS 响应非 JSON: ${text.slice(0, 200)}`)
    }
    return data
  } finally {
    clearTimeout(timer)
  }
}

async function postJsonResilient(baseUrl, pathname, body, opts = {}) {
  stats.totalRequests += 1
  if (isCircuitOpen(baseUrl)) {
    stats.circuitFastFails += 1
    const c = getCircuit(baseUrl)
    throw new Error(`PMIS 熔断保护中（${c.lastError || '上游连接异常'}）`)
  }

  await acquireSlot()
  try {
    const maxAttempts = opts.allowRetry ? 2 : 1
    let lastErr = null
    for (let attempt = 1; attempt <= maxAttempts; attempt++) {
      try {
        const data = await rawPostJson(baseUrl, pathname, body, opts)
        recordSuccess(baseUrl)
        return data
      } catch (err) {
        lastErr = err
        if (attempt < maxAttempts && isRetryableError(err)) {
          stats.retries += 1
          await delay(120 + Math.floor(Math.random() * 120))
          continue
        }
        stats.upstreamErrors += 1
        recordFailure(baseUrl, err)
        throw err
      }
    }
    throw lastErr
  } finally {
    releaseSlot()
  }
}

function createPmisClient(config, userAgent) {
  function esc(value) {
    if (value == null) return ''
    return String(value).replace(/\\/g, '\\\\').replace(/'/g, "''")
  }

  async function query(sqls, options = {}) {
    const list = Array.isArray(sqls) ? sqls : [sqls]
    const ttlMs = options.cacheTtlMs != null ? Number(options.cacheTtlMs) : DEFAULT_QUERY_TTL_MS
    const cacheKey = `${config.baseUrl}|${JSON.stringify(list)}`
    const now = Date.now()
    const cached = queryCache.get(cacheKey)

    if (!options.noCache && ttlMs > 0 && cached && now - cached.at < ttlMs) {
      stats.cacheHits += 1
      return cloneData(cached.data)
    }

    if (!options.noDedupe && inflightQueries.has(cacheKey)) {
      stats.coalescedHits += 1
      const shared = await inflightQueries.get(cacheKey)
      return cloneData(shared)
    }

    const job = (async () => {
      try {
        const data = await postJsonResilient(
          config.baseUrl,
          'getDataListBySql.jsp',
          { sqlstring: list },
          { timeoutMs: config.timeoutMs, userAgent, allowRetry: true }
        )
        if (String(data.code) !== '10000') {
          throw new Error(data.msg || 'PMIS 查询失败')
        }
        const rows = data.data || []
        if (ttlMs > 0) setQueryCache(cacheKey, rows)
        return rows
      } catch (err) {
        // 上游抖动时若有 5 分钟内成功快照，优先陈旧兜底避免前端大量报错
        if (cached && Date.now() - cached.at < STALE_FALLBACK_MS) {
          stats.staleFallbacks += 1
          return cached.data
        }
        throw err
      } finally {
        inflightQueries.delete(cacheKey)
      }
    })()

    inflightQueries.set(cacheKey, job)
    const rows = await job
    return cloneData(rows)
  }

  async function queryOne(sql, options) {
    const rows = await query([sql], options)
    return rows[0] || []
  }

  async function execute(sqls) {
    const list = Array.isArray(sqls) ? sqls : [sqls]
    const data = await postJsonResilient(
      config.baseUrl,
      'updateInfo.jsp',
      { sqlstring: list },
      { timeoutMs: config.timeoutMs, userAgent, allowRetry: false }
    )
    const ok = String(data.code) === '10000' || String(data.msg || '').includes('成功')
    if (!ok) {
      throw new Error(data.msg || 'PMIS 写入失败')
    }
    invalidateQueryCache()
    return data
  }

  async function saveInfo(payload) {
    const data = await postJsonResilient(
      config.baseUrl,
      'saveInfo1.jsp',
      payload,
      { timeoutMs: config.timeoutMs, userAgent, allowRetry: false }
    )
    if (String(data.code) !== '10000') {
      throw new Error(data.msg || 'PMIS saveInfo 失败')
    }
    invalidateQueryCache()
    return data
  }

  function varcharField(comment, value, len = 255) {
    const v = value == null ? '' : String(value)
    return `varchar(${len}) NOT NULL DEFAULT '' COMMENT '${esc(comment)}';${v}`
  }

  function textField(comment, value) {
    const v = value == null ? '' : String(value)
    return `text COMMENT '${esc(comment)}';${v}`
  }

  return {
    esc,
    query,
    queryOne,
    execute,
    saveInfo,
    varcharField,
    textField,
    invalidateQueryCache
  }
}

function getTransportStats() {
  const circuits = {}
  for (const [base, c] of circuitByBase.entries()) {
    circuits[base] = {
      open: c.openUntil > Date.now(),
      consecutiveFailures: c.consecutiveFailures,
      lastError: c.lastError
    }
  }
  return {
    ...stats,
    activeCount,
    queuedCount: waitQueue.length,
    maxConcurrency: MAX_CONCURRENCY,
    cacheSize: queryCache.size,
    inflightQueries: inflightQueries.size,
    circuits
  }
}

module.exports = {
  createPmisClient,
  invalidateQueryCache,
  getTransportStats
}
