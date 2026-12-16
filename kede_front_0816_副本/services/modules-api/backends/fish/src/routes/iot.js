const express = require('express')
const { getLatest, getPropertiesHistory, getConfig, DEVICE_ID } = require('../iot/hflrwlClient')
const { mapToWaterLive } = require('../iot/mapWaterLive')
const { mapToWaterHistory } = require('../iot/mapWaterHistory')
const {
  persistFromLatest,
  loadLiveFromDbBySite,
  loadHistoryFromDbBySite,
  normalizeSiteKey,
  defaultWaterLiveSite
} = require('../iot/waterDb')
const { parseDeviceIds, jingkunSiteOptsForDevice } = require('../iot/jingkunDevices')
const { sampleOnce, getSamplerStatus } = require('../iot/waterSampler')

const router = express.Router()

const WATER_LIVE_CACHE_MS = Math.max(2000, Number(process.env.WATER_LIVE_CACHE_MS || 8000))
const WATER_HISTORY_CACHE_MS = Math.max(5000, Number(process.env.WATER_HISTORY_CACHE_MS || 30000))
const ROUTE_STALE_MS = 10 * 60 * 1000
const waterLiveCache = new Map()
const waterLiveInflight = new Map()
const waterHistoryCache = new Map()
const waterHistoryInflight = new Map()

function mentougouSiteOpts() {
  return {
    site: '门头沟',
    poolNamePrefix: '门头沟',
    poolCodePrefix: 'MTG',
    workshop: '门头沟',
    systemName: '门头沟系统',
    source: 'mentougou-hflrwl',
    rawPayloadId: 'mentougou'
  }
}

function resolveLiveDeviceId(site, queryDeviceId) {
  if (queryDeviceId) return String(queryDeviceId)
  if (site === 'jingkun') {
    const ids = parseDeviceIds()
    return ids[0] || DEVICE_ID
  }
  return DEVICE_ID
}

/** 原始 latest 属性（调试用） */
router.get('/latest', async (req, res) => {
  try {
    const deviceId = req.query.deviceId || DEVICE_ID
    const latest = await getLatest(deviceId)
    res.json({ code: 0, data: latest })
  } catch (err) {
    console.error('[fish/iot/latest]', err && err.message ? err.message : err)
    res.status(502).json({
      code: 502,
      message: (err && err.message) || 'IoT latest 拉取失败'
    })
  }
})

/**
 * 水质 live：?site=jingkun|mentougou（默认鲸鲲）
 * 读 PMIS 分池；失败再回上游 latest
 */
router.get('/water-live', async (req, res) => {
  const forceUpstream = String(req.query.force || '') === '1'
  const site = normalizeSiteKey(req.query.site || defaultWaterLiveSite())
  const deviceId = resolveLiveDeviceId(site, req.query.deviceId)
  const cacheKey = `${site}|${deviceId}`
  const cached = waterLiveCache.get(cacheKey)

  if (!forceUpstream && cached && Date.now() - cached.at < WATER_LIVE_CACHE_MS) {
    return res.json({ code: 0, data: cached.data })
  }

  try {
    let job = !forceUpstream ? waterLiveInflight.get(cacheKey) : null
    if (!job) {
      job = (async () => {
        if (!forceUpstream) {
          try {
            const fromDb = await loadLiveFromDbBySite(site)
            if (fromDb && (fromDb.pools || []).length) {
              try {
                const latest = await getLatest(deviceId)
                const siteOpts =
                  site === 'jingkun' ? jingkunSiteOptsForDevice(deviceId) : mentougouSiteOpts()
                const live = mapToWaterLive(latest, siteOpts)
                // 鲸鲲多设备：库内已是 A/B 分池真名，勿用单设备探头 idx 覆盖湖名
                if (site === 'mentougou') {
                  const byIdx = new Map((live.pools || []).map((p) => [Number(p.idx), p]))
                  fromDb.pools = (fromDb.pools || []).map((p) => {
                    const hit = byIdx.get(Number(p.idx))
                    if (!hit) return p
                    return {
                      ...p,
                      do_saturation: hit.do_saturation != null ? hit.do_saturation : p.do_saturation,
                      water_level: hit.water_level != null ? hit.water_level : p.water_level
                    }
                  })
                }
                fromDb.extras = Object.assign({}, fromDb.extras || {}, live.extras || {})
                if (live.monitorMetrics) {
                  fromDb.monitorMetrics = Object.assign({}, fromDb.monitorMetrics || {}, {
                    do_saturation: live.monitorMetrics.do_saturation,
                    water_level: live.monitorMetrics.water_level
                  })
                }
              } catch (enrichErr) {
                console.warn('[fish/iot/water-live] enrich', enrichErr && enrichErr.message)
              }
              waterLiveCache.set(cacheKey, { at: Date.now(), data: fromDb })
              return fromDb
            }
          } catch (dbErr) {
            console.warn('[fish/iot/water-live] db', dbErr && dbErr.message ? dbErr.message : dbErr)
          }
        }

        const latest = await getLatest(deviceId)
        const siteOpts = site === 'jingkun' ? jingkunSiteOptsForDevice(deviceId) : mentougouSiteOpts()
        let live
        try {
          const persisted = await persistFromLatest(latest, { writeHistory: true, siteOpts })
          live = persisted.live
        } catch (persistErr) {
          console.warn('[fish/iot/water-live] persist skip:', persistErr && persistErr.message)
          live = mapToWaterLive(latest, siteOpts)
        }
        const out = {
          ...live,
          source: live.source || (site === 'jingkun' ? 'jingkun-hflrwl' : 'mentougou-hflrwl')
        }
        waterLiveCache.set(cacheKey, { at: Date.now(), data: out })
        return out
      })().finally(() => {
        if (waterLiveInflight.get(cacheKey) === job) {
          waterLiveInflight.delete(cacheKey)
        }
      })
      if (!forceUpstream) waterLiveInflight.set(cacheKey, job)
    }

    const data = await job
    return res.json({ code: 0, data })
  } catch (err) {
    if (cached && Date.now() - cached.at < ROUTE_STALE_MS) {
      console.warn('[fish/iot/water-live] returning stale cache:', (err && err.message) || err)
      return res.json({ code: 0, data: cached.data })
    }
    console.error('[fish/iot/water-live]', err && err.message ? err.message : err)
    res.status(502).json({
      code: 502,
      message: (err && err.message) || '水质实时拉取失败'
    })
  }
})

/**
 * 水质历史：?site=jingkun|mentougou
 */
router.get('/water-history', async (req, res) => {
  const hours = Math.min(168, Math.max(1, Number(req.query.hours) || 168))
  const site = normalizeSiteKey(req.query.site || defaultWaterLiveSite())
  const deviceId = resolveLiveDeviceId(site, req.query.deviceId)
  const cacheKey = `${site}|${deviceId}|${hours}`
  const cached = waterHistoryCache.get(cacheKey)

  if (cached && Date.now() - cached.at < WATER_HISTORY_CACHE_MS) {
    return res.json({ code: 0, data: cached.data })
  }

  try {
    let job = waterHistoryInflight.get(cacheKey)
    if (!job) {
      job = (async () => {
        try {
          const fromDb = await loadHistoryFromDbBySite(site, hours)
          // 鲸鲲刚接入点数少也返回；门头沟仍要求一定点数
          const minPoints = site === 'jingkun' ? 1 : 6
          if (fromDb && (fromDb.history || []).length >= minPoints) {
            waterHistoryCache.set(cacheKey, { at: Date.now(), data: fromDb })
            return fromDb
          }
        } catch (dbErr) {
          console.warn('[fish/iot/water-history] db', dbErr && dbErr.message ? dbErr.message : dbErr)
        }

        const raw = await getPropertiesHistory(deviceId, { hours })
        const mapped = mapToWaterHistory(raw, {
          maxPoints: Math.max(96, Math.min(336, hours * 2))
        })
        waterHistoryCache.set(cacheKey, { at: Date.now(), data: mapped })
        return mapped
      })().finally(() => {
        if (waterHistoryInflight.get(cacheKey) === job) {
          waterHistoryInflight.delete(cacheKey)
        }
      })
      waterHistoryInflight.set(cacheKey, job)
    }

    const data = await job
    return res.json({ code: 0, data })
  } catch (err) {
    if (cached && Date.now() - cached.at < ROUTE_STALE_MS) {
      console.warn('[fish/iot/water-history] returning stale cache:', (err && err.message) || err)
      return res.json({ code: 0, data: cached.data })
    }
    console.error('[fish/iot/water-history]', err && err.message ? err.message : err)
    res.status(502).json({
      code: 502,
      message: (err && err.message) || '水质历史拉取失败'
    })
  }
})

/** 采样器状态 / 手动采一针 */
router.get('/sampler/status', (req, res) => {
  res.json({ code: 0, data: getSamplerStatus() })
})

router.post('/sampler/tick', async (req, res) => {
  try {
    const out = await sampleOnce({ writeHistory: true })
    res.json({ code: 0, data: out })
  } catch (err) {
    res.status(502).json({ code: 502, message: (err && err.message) || '采样失败' })
  }
})

router.get('/config', (req, res) => {
  res.json({
    code: 0,
    data: {
      ...getConfig(),
      defaultWaterLiveSite: defaultWaterLiveSite(),
      sampler: getSamplerStatus()
    }
  })
})

module.exports = router
