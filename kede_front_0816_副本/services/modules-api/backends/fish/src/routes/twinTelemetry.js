/**
 * 3D 数字孪生（循环水工艺 · 三维工作台）遥测快照
 * -----------------------------------------------------------------------------
 * 方案 A：本接口只读 PC 端的 MySQL（datong 库），转成 3D 项目 `TelemetrySource`
 * 约定的快照格式：{ at, offline, points: { '<设备key>': { 测点: 数值 } } }。
 *
 * 两个库表来源：
 *   1) datong.test_table_water_quality_realtime —— 池级水质（pH/DO/水温/浊度/ORP/氨氮）
 *      映射到四章的养殖池（节点 key = 场景:step:节点序号，序号由 3D 场景构建顺序决定）：
 *        · 跑道池系统 raceway：6 个系统（raceways:0/5/10/15/20/25）↔ 鲸鲲 A1#/A2# ~ F1#/F2# 两池均值
 *        · 鱼菜共生车间 aquaponics：fish:0/1/2 ↔ 门头沟 1#/2#/3#
 *        · RAS 工厂循环水 factory：fish1:0 ~ fish4:3 ↔ 鲸鲲 H1#/H2#/H3#/G1#
 *        · 养殖全周期 lifecycle：hatch/juvenile/smolt/grow/market/purge/pack ↔ 鲸鲲 H1/H2/H3/D1/E1/F1/C1
 *   2) datong.test_table_twin_device_realtime —— 现场设备测点（采样器从 hflrwl 网关写入）：
 *      循环泵频率、液位、氧锥出口 DO/ORP、植物区 pH 等，见 LIVE_MAP。
 * 只输出真实有值的测点；没有读数的不补 0（3D 端会把缺测显示为“—/等待采集”）。
 */
const express = require('express')
const { asyncHandler } = require('../utils/asyncHandler')
const datong = require('../iot/datongClient')
const { loadLatestProps } = require('../iot/twinDeviceDb')

const router = express.Router()

const REALTIME_TABLE = 'test_table_water_quality_realtime'

// 现场设备实时表（twinDeviceDb，采样器从网关写入）的测点 → 3D 设备测点。
// 布尔开关量不接：3D 的测点契约是数值，布尔按缺测处理。
const LIVE_MAP = [
  // 鱼菜共生车间（门头沟站）
  { key: 'aquaponics:oxygenCone:12', metric: 'do', prop: 'do_oxygen_1' },
  { key: 'aquaponics:oxygenCone:12', metric: 'orp', prop: 'orp_orp_1' },
  { key: 'aquaponics:plants:17', metric: 'ph', prop: 'ph_ph_1' },
  { key: 'aquaponics:pumpBasin:4', metric: 'level', prop: 'lel_level_1' },
  // RAS 工厂循环水
  { key: 'factory:oxygenCone:13', metric: 'do', prop: 'do_oxygen_1' },
  { key: 'factory:oxygenCone:13', metric: 'orp', prop: 'orp_orp_1' },
  { key: 'factory:plants:17', metric: 'ph', prop: 'ph_ph_1' },
  { key: 'factory:pumpBasin:5', metric: 'level', prop: 'lel_level_1' },
  // 跑道池系统
  { key: 'raceway:circulation:30', metric: 'hz', prop: 'cvt_freq_1' },
  { key: 'raceway:pond:36', metric: 'do', prop: 'do_oxygen_1' },
  { key: 'raceway:pond:36', metric: 'level', prop: 'lel_level_1' },
  { key: 'raceway:pumpBasin:4', metric: 'level', prop: 'lel_level_1' },
  { key: 'raceway:pumpBasin:9', metric: 'level', prop: 'lel_level_1' },
  { key: 'raceway:pumpBasin:14', metric: 'level', prop: 'lel_level_1' },
  { key: 'raceway:pumpBasin:19', metric: 'level', prop: 'lel_level_1' },
  { key: 'raceway:pumpBasin:24', metric: 'level', prop: 'lel_level_1' },
  { key: 'raceway:pumpBasin:29', metric: 'level', prop: 'lel_level_1' }
]

// pools 可以是 1 个池，也可以是 2 个池（同组取均值）
const TARGETS = [
  // 跑道池系统 —— 系统 01..06
  { key: 'raceway:raceways:0', pools: ['鲸鲲A1#', '鲸鲲A2#'] },
  { key: 'raceway:raceways:5', pools: ['鲸鲲B1#', '鲸鲲B2#'] },
  { key: 'raceway:raceways:10', pools: ['鲸鲲C1#', '鲸鲲C2#'] },
  { key: 'raceway:raceways:15', pools: ['鲸鲲D1#', '鲸鲲D2#'] },
  { key: 'raceway:raceways:20', pools: ['鲸鲲E1#', '鲸鲲E2#'] },
  { key: 'raceway:raceways:25', pools: ['鲸鲲F1#', '鲸鲲F2#'] },

  // 鱼菜共生车间 —— 养殖池 1/2/3
  { key: 'aquaponics:fish:0', pools: ['门头沟1#'] },
  { key: 'aquaponics:fish:1', pools: ['门头沟2#'] },
  { key: 'aquaponics:fish:2', pools: ['门头沟3#'] },

  // RAS 工厂循环水 —— 养殖池 1..4（G1# 目前没有读数，会显示等待采集）
  { key: 'factory:fish1:0', pools: ['鲸鲲H1#'] },
  { key: 'factory:fish2:1', pools: ['鲸鲲H2#'] },
  { key: 'factory:fish3:2', pools: ['鲸鲲H3#'] },
  { key: 'factory:fish4:3', pools: ['鲸鲲G1#'] },

  // 养殖全周期 —— 7 个阶段池（孵化开口/标粗/银化/大规格养成/商品鱼/净化/宰杀加工）
  { key: 'lifecycle:hatch:0', pools: ['鲸鲲H1#'] },
  { key: 'lifecycle:juvenile:1', pools: ['鲸鲲H2#'] },
  { key: 'lifecycle:smolt:2', pools: ['鲸鲲H3#'] },
  { key: 'lifecycle:grow:3', pools: ['鲸鲲D1#'] },
  { key: 'lifecycle:market:4', pools: ['鲸鲲E1#'] },
  { key: 'lifecycle:purge:5', pools: ['鲸鲲F1#'] },
  { key: 'lifecycle:pack:6', pools: ['鲸鲲C1#'] }
]

function num(v) {
  if (v === null || v === undefined) return null
  const s = String(v).trim()
  if (!s) return null
  const n = Number(s)
  return Number.isFinite(n) ? n : null
}

function groupAvg(values) {
  const xs = values.filter((x) => x !== null && x !== undefined)
  if (!xs.length) return null
  return Number((xs.reduce((s, x) => s + x, 0) / xs.length).toFixed(3))
}

function toMs(text) {
  if (!text) return 0
  const ms = Date.parse(String(text).trim().replace(' ', 'T'))
  return Number.isFinite(ms) ? ms : 0
}

router.get(
  '/',
  asyncHandler(async (req, res) => {
    const names = [...new Set(TARGETS.flatMap((t) => t.pools))]
    const placeholders = names.map(() => '?').join(',')
    const rows = await datong.query(
      `SELECT pool_name, ph, do_mg_l, water_temp, turbidity, orp, sample_time
         FROM ${REALTIME_TABLE}
        WHERE isDel = 0 AND pool_name IN (${placeholders})
        ORDER BY sample_time ASC, Id ASC`,
      names
    )

    // 每池只留 sample_time 最新的一行
    const latestByPool = new Map()
    for (const r of rows || []) {
      const key = String(r.pool_name || '').trim()
      if (!key) continue
      const prev = latestByPool.get(key)
      if (!prev || String(r.sample_time || '') >= String(prev.sample_time || '')) {
        latestByPool.set(key, r)
      }
    }

    const points = {}
    let latestText = ''
    for (const target of TARGETS) {
      const list = target.pools.map((p) => latestByPool.get(p)).filter(Boolean)
      if (!list.length) continue
      const bucket = {}
      const put = (metric, column) => {
        const v = groupAvg(list.map((r) => num(r[column])))
        if (v !== null) bucket[metric] = v
      }
      put('ph', 'ph')
      put('do', 'do_mg_l')
      put('temp', 'water_temp')
      put('turbidity', 'turbidity')
      put('orp', 'orp')
      if (Object.keys(bucket).length) {
        points[target.key] = bucket
        for (const r of list) {
          const t = String(r.sample_time || '')
          if (t > latestText) latestText = t
        }
      }
    }

    // ---- 现场设备实时表（datong.test_table_twin_device_realtime，采样器从网关写入）----
    // 方案 A：本接口只读数据库；布尔开关量写入的是 true/false，num() 返回 null 自动跳过
    try {
      const props = await loadLatestProps()
      for (const item of LIVE_MAP) {
        const v = num(props.get(item.prop))
        if (v === null) continue
        if (!points[item.key]) points[item.key] = {}
        points[item.key][item.metric] = Number(v.toFixed(3))
      }
    } catch (e) {
      console.warn('[twin-telemetry] 读取 twin 设备实时表失败:', (e && e.message) || e)
    }

    const hasData = Object.keys(points).length > 0
    res.set('Cache-Control', 'no-store')
    res.json({
      at: hasData ? toMs(latestText) || Date.now() : Date.now(),
      offline: !hasData,
      points
    })
  })
)

module.exports = router
