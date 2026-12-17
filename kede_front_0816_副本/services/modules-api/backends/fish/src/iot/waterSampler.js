/**
 * 水质定时采样：拉传感器 → modules-api → PMIS realtime/history
 * - 门头沟：DEVICE_ID → 门头沟1#/2#/3#
 * - 鲸鲲：两台设备 → 鲸鲲A1#/A2#、鲸鲲B1#/B2#
 */
const { getLatest, DEVICE_ID } = require('./hflrwlClient')
const { persistFromLatest } = require('./waterDb')
const { persistProps: persistTwinProps } = require('./twinDeviceDb')
const { parseDeviceIds, jingkunSiteOptsForDevice } = require('./jingkunDevices')

const INTERVAL_MS = Math.max(
  5000,
  Number(process.env.HFLRWL_SAMPLE_INTERVAL_MS || 30000)
)

const JINGKUN_ENABLED = String(process.env.HFLRWL_JINGKUN_ENABLED || 'true').toLowerCase() !== 'false'

let timer = null
let running = false
let lastOkAt = 0
let lastError = ''
let lastSaved = null
let lastJingkun = null
let tickCount = 0
let consecutiveFailures = 0
let nextAllowedAt = 0
const MAX_BACKOFF_MS = 5 * 60 * 1000

async function sampleMentougou({ writeHistory = true } = {}) {
  const latest = await getLatest(DEVICE_ID)
  // 3D 数字孪生：把现场网关的数值/开关量落库（test_table_twin_device_realtime），供 /api/telemetry 只读库
  let twinSaved = 0
  try {
    twinSaved = (await persistTwinProps(latest)).saved
  } catch (e) {
    console.warn('[fish/iot/sampler] twinDevice 落库失败:', (e && e.message) || e)
  }
  const { live, saved } = await persistFromLatest(latest, {
    writeHistory,
    siteOpts: {
      site: '门头沟',
      poolNamePrefix: '门头沟',
      poolCodePrefix: 'MTG',
      workshop: '门头沟',
      systemName: '门头沟系统',
      source: 'mentougou-hflrwl',
      rawPayloadId: 'mentougou'
    }
  })
  return { live, saved, twinSaved }
}

async function sampleJingkun({ writeHistory = true } = {}) {
  if (!JINGKUN_ENABLED) return { skipped: true, reason: 'disabled' }
  const ids = parseDeviceIds()
  const results = []
  for (const id of ids) {
    try {
      const latest = await getLatest(id)
      const siteOpts = jingkunSiteOptsForDevice(id)
      const { live, saved } = await persistFromLatest(latest, { writeHistory, siteOpts })
      results.push({
        ok: true,
        deviceId: id,
        saved: saved && saved.saved,
        skipped: saved && saved.skipped,
        asOf: live && live.waterAsOf,
        pools: ((live && live.pools) || []).map((p) => p.lake_name)
      })
    } catch (err) {
      results.push({ ok: false, deviceId: id, error: String((err && err.message) || err) })
    }
  }
  return { results }
}

async function sampleOnce({ writeHistory = true, force = false } = {}) {
  if (running) return { skipped: true, reason: 'inflight' }
  if (!force && nextAllowedAt > Date.now()) {
    return { skipped: true, reason: 'backoff' }
  }
  running = true
  try {
    const mentougou = await sampleMentougou({ writeHistory })
    const jingkun = await sampleJingkun({ writeHistory })

    lastOkAt = Date.now()
    lastError = ''
    lastSaved = mentougou.saved
    lastJingkun = jingkun
    consecutiveFailures = 0
    nextAllowedAt = 0
    tickCount += 1

    const jkFail = ((jingkun && jingkun.results) || []).filter((r) => !r.ok)
    if (jkFail.length) {
      lastError = jkFail.map((r) => `${r.deviceId}:${r.error}`).join('; ')
    }

    if (tickCount <= 3 || tickCount % 20 === 0) {
      const jkSaved = ((jingkun && jingkun.results) || [])
        .filter((r) => r.ok)
        .reduce((n, r) => n + (Number(r.saved) || 0), 0)
      console.log(
        `[fish/iot/sampler] ok mtg_saved=${mentougou.saved && mentougou.saved.saved} twin_saved=${mentougou.twinSaved || 0} jk_pmis_saved=${jkSaved} asOf=${mentougou.live && mentougou.live.waterAsOf} tick=${tickCount}`
      )
    }
    return { ok: true, mentougou, jingkun }
  } catch (err) {
    lastError = String((err && err.message) || err)
    consecutiveFailures += 1
    const backoffMs = Math.min(MAX_BACKOFF_MS, INTERVAL_MS * Math.pow(2, Math.min(consecutiveFailures - 1, 4)))
    nextAllowedAt = Date.now() + backoffMs
    if (consecutiveFailures <= 3 || consecutiveFailures % 10 === 0) {
      console.warn(`[fish/iot/sampler] fail(#${consecutiveFailures}, backoff=${Math.round(backoffMs / 1000)}s):`, lastError)
    }
    return { ok: false, error: lastError }
  } finally {
    running = false
  }
}

function startWaterSampler() {
  if (timer) return getSamplerStatus()
  console.log(
    `[fish/iot/sampler] start interval=${INTERVAL_MS}ms jingkun=${JINGKUN_ENABLED ? parseDeviceIds().join(',') : 'off'} target=PMIS`
  )
  sampleOnce({ writeHistory: true }).catch(() => {})
  timer = setInterval(() => {
    sampleOnce({ writeHistory: true }).catch(() => {})
  }, INTERVAL_MS)
  if (typeof timer.unref === 'function') timer.unref()
  return getSamplerStatus()
}

function stopWaterSampler() {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
}

function getSamplerStatus() {
  return {
    running: !!timer,
    inflight: running,
    intervalMs: INTERVAL_MS,
    jingkunEnabled: JINGKUN_ENABLED,
    jingkunDevices: parseDeviceIds(),
    jingkunTarget: 'pmis',
    lastOkAt: lastOkAt || null,
    lastError: lastError || '',
    lastSaved,
    lastJingkun,
    tickCount
  }
}

module.exports = {
  sampleOnce,
  sampleMentougou,
  sampleJingkun,
  startWaterSampler,
  stopWaterSampler,
  getSamplerStatus,
  INTERVAL_MS
}
