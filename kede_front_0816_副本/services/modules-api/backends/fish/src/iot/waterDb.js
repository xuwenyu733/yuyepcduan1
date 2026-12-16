/**
 * 水质 → PMIS 库 datong 表读写（与 Tomcat JSP 同库）
 * realtime: test_table_water_quality_realtime
 * history:  test_table_water_quality_history
 *
 * 默认 MySQL 直连，避免 Tomcat 掉线/熔断导致采样与页面读库中断。
 */
const datong = require('./datongClient')
const { EXISTING } = require('../pmis/tables')
const { mapToWaterLive } = require('./mapWaterLive')

const REALTIME = EXISTING.waterQualityRealtime
const HISTORY = EXISTING.waterQualityHistory

function s(v) {
  if (v == null || v === '') return ''
  return String(v)
}

function formatTs(ts) {
  if (!ts) {
    const d = new Date()
    const p = (n) => String(n).padStart(2, '0')
    return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
  }
  const d = new Date(typeof ts === 'number' && ts < 1e12 ? ts * 1000 : ts)
  if (Number.isNaN(d.getTime())) return s(ts)
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

function poolCodeOf(idx, prefix = 'MTG') {
  return `${prefix}-${idx}`
}

/** 从 mapToWaterLive 结果拆成可入库行（分池） */
function liveToDbRows(live) {
  const asOf = (live && live.waterAsOf) || formatTs()
  const workshop = (live && live.workshop) || '门头沟'
  const systemName = (live && live.systemName) || '门头沟系统'
  const codePrefix = (live && live.poolCodePrefix) || 'MTG'
  const rawPayloadId = (live && live.rawPayloadId) || 'mentougou'
  const shared = {}
  for (const m of (live && live.waterRealtime) || []) {
    if (!m || !m.key) continue
    shared[m.key] = m.value
  }
  const rows = []
  for (const p of (live && live.pools) || []) {
    if (!p) continue
    const idx = p.idx || p.probeNo || 1
    rows.push({
      pool_name: p.lake_name || p.name || `${workshop}${idx}#`,
      pool_code: poolCodeOf(idx, codePrefix),
      workshop,
      system_name: systemName,
      raw_payload_id: rawPayloadId,
      ph: s(p.lake_ph != null ? p.lake_ph : shared.ph),
      do_mg_l: s(p.lake_do),
      water_temp: s(p.lake_temp),
      turbidity: s(p.lake_tubid != null ? p.lake_tubid : shared.turbidity),
      orp: s(p.lake_orp != null ? p.lake_orp : shared.orp),
      alkalinity: '',
      hardness: '',
      nitrate: '',
      ammonia: '',
      nitrite: '',
      co2: s(p.lake_co2 != null ? p.lake_co2 : shared.co2),
      tss: '',
      total_phosphorus: '',
      total_nitrogen: '',
      gsm: '',
      mib: '',
      sensor_status: 'normal',
      sample_time: asOf,
      report_time: asOf
    })
  }
  return rows
}

async function findRealtimeByPoolName(poolName) {
  const rows = await datong.query(
    `SELECT Id, sample_time FROM ${REALTIME} WHERE isDel=0 AND pool_name=? ORDER BY Id DESC LIMIT 1`,
    [poolName]
  )
  const hit = rows[0]
  if (!hit || hit.Id == null) return null
  return { id: Number(hit.Id), sample_time: String(hit.sample_time || '') }
}

async function upsertRealtimeRow(row) {
  const existing = await findRealtimeByPoolName(row.pool_name)
  // 设备同一帧（sample_time 未变）：不重复 update / 不写 history
  if (existing && existing.sample_time && existing.sample_time === String(row.sample_time || '')) {
    return { action: 'skip', id: existing.id, skipped: true }
  }
  if (existing && existing.id) {
    await datong.execute(
      `UPDATE ${REALTIME} SET ph=?, do_mg_l=?, water_temp=?, turbidity=?, orp=?, co2=?,
        sensor_status=?, sample_time=?, report_time=?, pool_code=?, workshop=?, system_name=?
       WHERE Id=?`,
      [
        row.ph,
        row.do_mg_l,
        row.water_temp,
        row.turbidity,
        row.orp,
        row.co2,
        row.sensor_status,
        row.sample_time,
        row.report_time,
        row.pool_code,
        row.workshop,
        row.system_name,
        existing.id
      ]
    )
    return { action: 'update', id: existing.id, skipped: false }
  }
  const result = await datong.execute(
    `INSERT INTO ${REALTIME} (
      isDel, recId, pool_name, ph, do_mg_l, water_temp, turbidity, orp, alkalinity, hardness,
      nitrate, ammonia, nitrite, co2, tss, total_phosphorus, total_nitrogen, gsm, mib,
      sensor_status, sample_time, report_time, pool_code, workshop, system_name
    ) VALUES (
      0, 0, ?, ?, ?, ?, ?, ?, ?, ?,
      ?, ?, ?, ?, ?, ?, ?, ?, ?,
      ?, ?, ?, ?, ?, ?
    )`,
    [
      row.pool_name,
      row.ph,
      row.do_mg_l,
      row.water_temp,
      row.turbidity,
      row.orp,
      row.alkalinity,
      row.hardness,
      row.nitrate,
      row.ammonia,
      row.nitrite,
      row.co2,
      row.tss,
      row.total_phosphorus,
      row.total_nitrogen,
      row.gsm,
      row.mib,
      row.sensor_status,
      row.sample_time,
      row.report_time,
      row.pool_code,
      row.workshop,
      row.system_name
    ]
  )
  return { action: 'insert', id: result && result.insertId, skipped: false }
}

async function insertHistoryRow(row) {
  const rawId = row.raw_payload_id || 'mentougou'
  await datong.execute(
    `INSERT INTO ${HISTORY} (
      isDel, recId, pool_name, ph, do_mg_l, water_temp, turbidity, orp, alkalinity, hardness,
      nitrate, ammonia, nitrite, co2, tss, total_phosphorus, total_nitrogen, gsm, mib,
      sensor_code, sensor_status, sample_time, report_time, raw_payload_id
    ) VALUES (
      0, 0, ?, ?, ?, ?, ?, ?, ?, ?,
      ?, ?, ?, ?, ?, ?, ?, ?, ?,
      ?, ?, ?, ?, ?
    )`,
    [
      row.pool_name,
      row.ph,
      row.do_mg_l,
      row.water_temp,
      row.turbidity,
      row.orp,
      row.alkalinity,
      row.hardness,
      row.nitrate,
      row.ammonia,
      row.nitrite,
      row.co2,
      row.tss,
      row.total_phosphorus,
      row.total_nitrogen,
      row.gsm,
      row.mib,
      row.pool_code,
      row.sensor_status,
      row.sample_time,
      row.report_time,
      rawId
    ]
  )
}

/**
 * 把一次 live 快照写入 realtime（upsert）+ history（仅 sample_time 变化时 insert）
 */
async function persistLiveSnapshot(live, { writeHistory = true } = {}) {
  const rows = liveToDbRows(live)
  if (!rows.length) return { saved: 0, skipped: 0, rows: [] }
  const results = []
  let skipped = 0
  for (const row of rows) {
    const r = await upsertRealtimeRow(row)
    if (r.skipped) {
      skipped += 1
      results.push({ pool: row.pool_name, ...r, sample_time: row.sample_time })
      continue
    }
    if (writeHistory) await insertHistoryRow(row)
    results.push({ pool: row.pool_name, ...r, sample_time: row.sample_time })
  }
  return {
    saved: results.length - skipped,
    skipped,
    rows: results
  }
}

function numOrNull(v) {
  if (v == null || v === '') return null
  const n = Number(v)
  return Number.isFinite(n) ? n : null
}

/**
 * 从 realtime 表读门头沟分池，组装与 mapToWaterLive 同结构
 */
async function loadMentougouLiveFromDb() {
  const rows = await datong.query(
    `SELECT * FROM ${REALTIME} WHERE isDel=0 AND (pool_name LIKE '门头沟%' OR pool_code LIKE 'MTG-%') ORDER BY pool_code ASC, Id ASC`
  )
  if (!rows || !rows.length) return null

  // 同池多名时取最新 sample_time
  const byPool = new Map()
  for (const r of rows) {
    const key = r.pool_name || r.pool_code
    if (!key) continue
    const prev = byPool.get(key)
    if (!prev || String(r.sample_time || '') >= String(prev.sample_time || '')) {
      byPool.set(key, r)
    }
  }
  const list = [...byPool.values()]
  if (!list.length) return null

  const pools = list.map((r, i) => {
    const m = String(r.pool_name || '').match(/(\d+)#/)
    const idx = m ? Number(m[1]) : i + 1
    return {
      idx,
      probeNo: idx,
      name: r.pool_name,
      lake_name: r.pool_name,
      lake_do: numOrNull(r.do_mg_l),
      lake_temp: numOrNull(r.water_temp),
      lake_ph: numOrNull(r.ph),
      lake_tubid: numOrNull(r.turbidity),
      lake_orp: numOrNull(r.orp),
      lake_an: numOrNull(r.ammonia),
      lake_co2: numOrNull(r.co2),
      lake_alkalin: numOrNull(r.alkalinity),
      lake_hard: numOrNull(r.hardness),
      lake_nirate: numOrNull(r.nitrate),
      lake_tss: numOrNull(r.tss),
      lake_p: numOrNull(r.total_phosphorus),
      lake_n: numOrNull(r.total_nitrogen),
      exact: true
    }
  })

  const avg = (arr) => {
    const vals = arr.filter((v) => v != null)
    if (!vals.length) return null
    return Number((vals.reduce((a, b) => a + b, 0) / vals.length).toFixed(2))
  }

  const sampleTime = list.map((r) => r.sample_time || r.report_time).filter(Boolean).sort().slice(-1)[0] || ''
  const waterAsOfTs = sampleTime ? new Date(String(sampleTime).replace(/-/g, '/')).getTime() : 0

  const ph = avg(pools.map((p) => p.lake_ph))
  const oxygen = avg(pools.map((p) => p.lake_do))
  const temp = avg(pools.map((p) => p.lake_temp))
  const turbidity = avg(pools.map((p) => p.lake_tubid))
  const orp = avg(pools.map((p) => p.lake_orp))
  const co2 = avg(pools.map((p) => p.lake_co2))

  const waterItem = (name, unit, value, range, key) => ({
    name,
    unit,
    value: value != null ? Number(value) : null,
    range,
    status: value == null ? 'unknown' : 'normal',
    key
  })

  return {
    source: 'mentougou-db',
    deviceId: '',
    waterAsOf: sampleTime,
    waterAsOfTs: Number.isFinite(waterAsOfTs) ? waterAsOfTs : 0,
    waterRealtime: [
      waterItem('水温', '°C', temp, '10-30', 'temp'),
      waterItem('pH值', '', ph, '6.5-8.5', 'ph'),
      waterItem('溶解氧', 'mg/L', oxygen, '≥5.0', 'oxygen'),
      waterItem('氨氮', 'mg/L', null, '<0.5', 'ammonia'),
      waterItem('浊度', 'NTU', turbidity, '0-5', 'turbidity'),
      waterItem('ORP', 'mV', orp, '200-600', 'orp'),
      waterItem('碱度', 'mg/L', null, '80-250', 'alkalinity'),
      waterItem('硬度', 'mg/L', null, '100-300', 'hardness'),
      waterItem('硝酸盐', 'mg/L', null, '0-35', 'nitrate'),
      waterItem('二氧化碳', 'mg/L', co2, '0-15', 'co2'),
      waterItem('TSS', 'mg/L', null, '0-20', 'tss'),
      waterItem('总磷', 'mg/L', null, '0-1', 'tp'),
      waterItem('总氮', 'mg/L', null, '0-10', 'tn')
    ],
    waterTrend: [],
    pools,
    monitorMetrics: {
      do_mg_l: oxygen,
      ph,
      ammonia: null,
      water_temp: temp,
      turbidity,
      orp,
      co2
    },
    extras: {},
    rawCount: list.length
  }
}

/**
 * 从 history 表读出门头沟趋势行（对齐前端 history_data）
 */
async function loadMentougouHistoryFromDb(hours = 168) {
  const h = Math.min(168, Math.max(1, Number(hours) || 168))
  const end = Date.now()
  const start = end - h * 3600 * 1000
  const startStr = formatTs(start)
  // 取窗口内最新 5000 行，再反转为升序，避免行数涨破后永远卡在最早一段
  const rowsDesc = await datong.query(
    `SELECT * FROM ${HISTORY} WHERE isDel=0 AND (pool_name LIKE '门头沟%' OR sensor_code LIKE 'MTG-%') AND sample_time>=? ORDER BY sample_time DESC LIMIT 5000`,
    [startStr]
  )
  const rows = (rowsDesc || []).slice().reverse()
  if (!rows.length) return { history: [], pointCount: 0, hours: h }

  // 降采样：按池 + 时间桶
  const maxPoints = Math.max(96, Math.min(336, h * 2))
  const bucketMs = Math.max(60_000, Math.ceil((h * 3600 * 1000) / maxPoints))
  const buckets = new Map() // key = pool|bucket -> row

  for (const r of rows) {
    const ts = new Date(String(r.sample_time || r.createdTime || '').replace(/-/g, '/')).getTime()
    if (!Number.isFinite(ts)) continue
    const b = Math.floor(ts / bucketMs) * bucketMs
    const pool = r.pool_name || r.sensor_code || '门头沟'
    const key = `${pool}|${b}`
    const prev = buckets.get(key)
    if (!prev || ts >= prev._ts) {
      buckets.set(key, { ...r, _ts: ts })
    }
  }

  let hid = 1
  const history = [...buckets.values()]
    .sort((a, b) => a._ts - b._ts || String(a.pool_name).localeCompare(String(b.pool_name)))
    .map((r) => ({
      Id: hid++,
      lake_name: r.pool_name,
      created_time: r.sample_time || formatTs(r._ts),
      created_ts: r._ts,
      lake_temp: numOrNull(r.water_temp),
      lake_do: numOrNull(r.do_mg_l),
      lake_ph: numOrNull(r.ph),
      lake_an: numOrNull(r.ammonia),
      lake_tubid: numOrNull(r.turbidity),
      lake_orp: numOrNull(r.orp),
      lake_alkalin: numOrNull(r.alkalinity),
      lake_hard: numOrNull(r.hardness),
      lake_nirate: numOrNull(r.nitrate),
      lake_co2: numOrNull(r.co2),
      lake_tss: numOrNull(r.tss),
      lake_p: numOrNull(r.total_phosphorus),
      lake_n: numOrNull(r.total_nitrogen),
      isDel: 0
    }))

  return {
    source: 'mentougou-db',
    hours: h,
    history,
    pointCount: history.length
  }
}

/**
 * 从 history 表读鲸鲲趋势（同表，按池名/sensor_code/raw_payload_id 过滤）
 */
async function loadJingkunHistoryFromDb(hours = 168) {
  const h = Math.min(168, Math.max(1, Number(hours) || 168))
  const end = Date.now()
  const start = end - h * 3600 * 1000
  const startStr = formatTs(start)
  const rowsDesc = await datong.query(
    `SELECT * FROM ${HISTORY} WHERE isDel=0 AND (pool_name LIKE '鲸鲲%' OR sensor_code LIKE 'JK-%' OR raw_payload_id='jingkun') AND sample_time>=? ORDER BY sample_time DESC LIMIT 5000`,
    [startStr]
  )
  const rows = (rowsDesc || []).slice().reverse()
  if (!rows.length) return { history: [], pointCount: 0, hours: h, source: 'jingkun-db' }

  const maxPoints = Math.max(96, Math.min(336, h * 2))
  const bucketMs = Math.max(60_000, Math.ceil((h * 3600 * 1000) / maxPoints))
  const buckets = new Map()

  for (const r of rows) {
    const ts = new Date(String(r.sample_time || r.createdTime || '').replace(/-/g, '/')).getTime()
    if (!Number.isFinite(ts)) continue
    const b = Math.floor(ts / bucketMs) * bucketMs
    const pool = r.pool_name || r.sensor_code || '鲸鲲'
    const key = `${pool}|${b}`
    const prev = buckets.get(key)
    if (!prev || ts >= prev._ts) {
      buckets.set(key, { ...r, _ts: ts })
    }
  }

  let hid = 1
  const history = [...buckets.values()]
    .sort((a, b) => a._ts - b._ts || String(a.pool_name).localeCompare(String(b.pool_name)))
    .map((r) => ({
      Id: hid++,
      lake_name: r.pool_name,
      created_time: r.sample_time || formatTs(r._ts),
      created_ts: r._ts,
      lake_temp: numOrNull(r.water_temp),
      lake_do: numOrNull(r.do_mg_l),
      lake_ph: numOrNull(r.ph),
      lake_an: numOrNull(r.ammonia),
      lake_tubid: numOrNull(r.turbidity),
      lake_orp: numOrNull(r.orp),
      lake_alkalin: numOrNull(r.alkalinity),
      lake_hard: numOrNull(r.hardness),
      lake_nirate: numOrNull(r.nitrate),
      lake_co2: numOrNull(r.co2),
      lake_tss: numOrNull(r.tss),
      lake_p: numOrNull(r.total_phosphorus),
      lake_n: numOrNull(r.total_nitrogen),
      isDel: 0
    }))

  return {
    source: 'jingkun-db',
    hours: h,
    history,
    pointCount: history.length
  }
}

/** 供外部：latest → live → 入库（siteOpts 区分门头沟 / 鲸鲲） */
async function persistFromLatest(latest, opts) {
  const siteOpts = (opts && opts.siteOpts) || {}
  const live = mapToWaterLive(latest, siteOpts)
  const saved = await persistLiveSnapshot(live, opts)
  return { live, saved }
}

/**
 * 从 realtime 表读鲸鲲分池（与门头沟同表分流）
 */
async function loadJingkunLiveFromDb() {
  const rows = await datong.query(
    `SELECT * FROM ${REALTIME} WHERE isDel=0 AND (pool_name LIKE '鲸鲲%' OR pool_code LIKE 'JK-%' OR workshop='鲸鲲') ORDER BY pool_code ASC, Id ASC`
  )
  if (!rows || !rows.length) return null

  const byPool = new Map()
  for (const r of rows) {
    const key = r.pool_name || r.pool_code
    if (!key) continue
    const prev = byPool.get(key)
    if (!prev || String(r.sample_time || '') >= String(prev.sample_time || '')) {
      byPool.set(key, r)
    }
  }
  const list = [...byPool.values()]
  if (!list.length) return null

  const pools = list.map((r, i) => {
    const m = String(r.pool_name || '').match(/(\d+)#/)
    const idx = m ? Number(m[1]) : i + 1
    return {
      idx,
      probeNo: idx,
      name: r.pool_name,
      lake_name: r.pool_name,
      lake_do: numOrNull(r.do_mg_l),
      lake_temp: numOrNull(r.water_temp),
      lake_ph: numOrNull(r.ph),
      lake_tubid: numOrNull(r.turbidity),
      lake_orp: numOrNull(r.orp),
      lake_an: numOrNull(r.ammonia),
      lake_co2: numOrNull(r.co2),
      lake_alkalin: numOrNull(r.alkalinity),
      lake_hard: numOrNull(r.hardness),
      lake_nirate: numOrNull(r.nitrate),
      lake_tss: numOrNull(r.tss),
      lake_p: numOrNull(r.total_phosphorus),
      lake_n: numOrNull(r.total_nitrogen),
      exact: true
    }
  })

  const avg = (arr) => {
    const vals = arr.filter((v) => v != null)
    if (!vals.length) return null
    return Number((vals.reduce((a, b) => a + b, 0) / vals.length).toFixed(2))
  }

  const sampleTime = list.map((r) => r.sample_time || r.report_time).filter(Boolean).sort().slice(-1)[0] || ''
  const waterAsOfTs = sampleTime ? new Date(String(sampleTime).replace(/-/g, '/')).getTime() : 0

  const ph = avg(pools.map((p) => p.lake_ph))
  const oxygen = avg(pools.map((p) => p.lake_do))
  const temp = avg(pools.map((p) => p.lake_temp))
  const turbidity = avg(pools.map((p) => p.lake_tubid))
  const orp = avg(pools.map((p) => p.lake_orp))
  const co2 = avg(pools.map((p) => p.lake_co2))

  const waterItem = (name, unit, value, range, key) => ({
    name,
    unit,
    value: value != null ? Number(value) : null,
    range,
    status: value == null ? 'unknown' : 'normal',
    key
  })

  return {
    source: 'jingkun-db',
    deviceId: '',
    waterAsOf: sampleTime,
    waterAsOfTs: Number.isFinite(waterAsOfTs) ? waterAsOfTs : 0,
    waterRealtime: [
      waterItem('水温', '°C', temp, '10-30', 'temp'),
      waterItem('pH值', '', ph, '6.5-8.5', 'ph'),
      waterItem('溶解氧', 'mg/L', oxygen, '≥5.0', 'oxygen'),
      waterItem('氨氮', 'mg/L', null, '<0.5', 'ammonia'),
      waterItem('浊度', 'NTU', turbidity, '0-5', 'turbidity'),
      waterItem('ORP', 'mV', orp, '200-600', 'orp'),
      waterItem('碱度', 'mg/L', null, '80-250', 'alkalinity'),
      waterItem('硬度', 'mg/L', null, '100-300', 'hardness'),
      waterItem('硝酸盐', 'mg/L', null, '0-35', 'nitrate'),
      waterItem('二氧化碳', 'mg/L', co2, '0-15', 'co2'),
      waterItem('TSS', 'mg/L', null, '0-20', 'tss'),
      waterItem('总磷', 'mg/L', null, '0-1', 'tp'),
      waterItem('总氮', 'mg/L', null, '0-10', 'tn')
    ],
    waterTrend: [],
    pools,
    monitorMetrics: {
      do_mg_l: oxygen,
      ph,
      ammonia: null,
      water_temp: temp,
      turbidity,
      orp,
      co2
    },
    extras: {},
    rawCount: list.length
  }
}

function normalizeSiteKey(site) {
  const s = String(site || '').trim().toLowerCase()
  if (!s || s === 'jingkun' || s === '鲸鲲' || s === '京昆' || s === 'jk') return 'jingkun'
  if (s === 'mentougou' || s === '门头沟' || s === 'mtg') return 'mentougou'
  return s
}

/** 页面默认读哪套实时：鲸鲲优先（可 WATER_LIVE_DEFAULT_SITE=mentougou 回切） */
function defaultWaterLiveSite() {
  return normalizeSiteKey(process.env.WATER_LIVE_DEFAULT_SITE || 'jingkun')
}

async function loadLiveFromDbBySite(site) {
  const key = normalizeSiteKey(site || defaultWaterLiveSite())
  if (key === 'mentougou') return loadMentougouLiveFromDb()
  return loadJingkunLiveFromDb()
}

async function loadHistoryFromDbBySite(site, hours) {
  const key = normalizeSiteKey(site || defaultWaterLiveSite())
  if (key === 'mentougou') return loadMentougouHistoryFromDb(hours)
  return loadJingkunHistoryFromDb(hours)
}

module.exports = {
  liveToDbRows,
  persistLiveSnapshot,
  persistFromLatest,
  loadMentougouLiveFromDb,
  loadMentougouHistoryFromDb,
  loadJingkunLiveFromDb,
  loadJingkunHistoryFromDb,
  loadLiveFromDbBySite,
  loadHistoryFromDbBySite,
  normalizeSiteKey,
  defaultWaterLiveSite,
  formatTs
}
