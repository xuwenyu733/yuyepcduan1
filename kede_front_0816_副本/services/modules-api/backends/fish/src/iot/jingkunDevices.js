/**
 * 鲸鲲/京昆基地 IoT 设备
 * - PMIS 水质分池命名（jingkunSiteOptsForDevice）
 * - yudao1 zk_device / zk_device_record 映射（buildDeviceConfigs）
 */
const crypto = require('crypto')

const DEPT_ID = Number(process.env.JINGKUN_DEPT_ID || 121)
const TENANT_ID = Number(process.env.YUDAO_TENANT_ID || 1)
/** 与生产记录白名单一致：默认挂鱼菜共生车间（id=21） */
const WORKSHOP_NAME = process.env.JINGKUN_WORKSHOP_NAME || '鱼菜共生车间'
const WORKSHOP_ID = Number(process.env.JINGKUN_WORKSHOP_ID || 21)

const DEFAULT_IDS =
  '865445080179626,865445080145726,865445080145767,865445080178107,' +
  '865445080145643,865445080145189,869667071530808,868898083064541'

/** 个别设备探头数（未列出默认 2）——供 PMIS 水质 live */
const MAX_PROBES_BY_DEVICE = {
  '868898083064541': 3
}

/** 写入 zk_device_record 的水质相关属性（与大屏 WATER_METRIC_IDS 对齐） */
const PERSIST_METRICS = [
  'do_oxygen_1',
  'do_oxygen_2',
  'do_temp_1',
  'do_temp_2',
  'do_oxyper_1',
  'do_oxyper_2',
  'do_nh4_1',
  'do_nh4_2',
  'ph_ph_1',
  'orp_orp_1',
  'ntu_ntu_1',
  'lel_level_1',
  'TSs_TSs_1',
  'alk_alk_1',
  'hard_hard_1',
  'no3_no3_1',
  'wq_co2_1',
  'tp_tp_1',
  'tn_tn_1'
]

const METRIC_META = {
  do_oxygen_1: { name: '1#溶氧', unit: 'mg/L' },
  do_oxygen_2: { name: '2#溶氧', unit: 'mg/L' },
  do_temp_1: { name: '1#水温', unit: '°C' },
  do_temp_2: { name: '2#水温', unit: '°C' },
  do_oxyper_1: { name: '1#氧饱和度', unit: '%' },
  do_oxyper_2: { name: '2#氧饱和度', unit: '%' },
  do_nh4_1: { name: '1#氨氮', unit: 'mg/L' },
  do_nh4_2: { name: '2#氨氮', unit: 'mg/L' },
  ph_ph_1: { name: 'pH值', unit: '' },
  orp_orp_1: { name: '氧化还原电位', unit: 'mV' },
  ntu_ntu_1: { name: '浊度', unit: 'NTU' },
  lel_level_1: { name: '水位', unit: 'cm' },
  TSs_TSs_1: { name: '总悬浮物', unit: 'mg/L' },
  alk_alk_1: { name: '碱度', unit: 'mg/L' },
  hard_hard_1: { name: '硬度', unit: 'mg/L' },
  no3_no3_1: { name: '硝酸盐', unit: 'mg/L' },
  wq_co2_1: { name: '二氧化碳', unit: 'mg/L' },
  tp_tp_1: { name: '总磷', unit: 'mg/L' },
  tn_tn_1: { name: '总氮', unit: 'mg/L' }
}

/** 京昆鱼池（dept=121）按序轮询绑定 */
const JINGKUN_PONDS = [
  { pondId: 355, pondName: '鱼菜共生系统-1号池', workshopName: '鱼菜共生车间', workshopId: 21 },
  { pondId: 356, pondName: '鱼菜共生系统-2号池', workshopName: '鱼菜共生车间', workshopId: 21 },
  { pondId: 357, pondName: '鱼菜共生系统-3号池', workshopName: '鱼菜共生车间', workshopId: 21 },
  { pondId: 358, pondName: '跑道池1系统-1号池', workshopName: '跑道池车间', workshopId: 22 },
  { pondId: 359, pondName: '跑道池1系统-2号池', workshopName: '跑道池车间', workshopId: 22 },
  { pondId: 360, pondName: '跑道池2系统-1号池', workshopName: '跑道池车间', workshopId: 22 },
  { pondId: 361, pondName: '跑道池2系统-2号池', workshopName: '跑道池车间', workshopId: 22 },
  { pondId: 362, pondName: '跑道池3系统-1号池', workshopName: '跑道池车间', workshopId: 22 }
]

function parseDeviceIds() {
  const raw = String(process.env.HFLRWL_JINGKUN_DEVICE_IDS || DEFAULT_IDS)
  return raw
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean)
}

/**
 * 每台设备对应 PMIS 分池前缀：鲸鲲A1#/A2# … 鲸鲲H1#/H2#/H3#
 * @param {string} deviceId
 */
function jingkunSiteOptsForDevice(deviceId) {
  const ids = parseDeviceIds()
  const idx = Math.max(0, ids.indexOf(String(deviceId)))
  const letter = String.fromCharCode(65 + (idx >= 0 ? idx : 0)) // A, B, ...
  const maxProbes = MAX_PROBES_BY_DEVICE[String(deviceId)] || 2
  return {
    site: '鲸鲲',
    poolNamePrefix: `鲸鲲${letter}`,
    poolCodePrefix: `JK-${letter}`,
    workshop: '鲸鲲',
    systemName: '鲸鲲系统',
    source: 'jingkun-hflrwl',
    rawPayloadId: 'jingkun',
    maxProbes
  }
}

/**
 * yudao 设备行：每台设备绑 2 口池（探头1/探头2），车间与生产记录白名单一致
 */
function buildDeviceConfigs() {
  const ids = parseDeviceIds()
  return ids.map((deviceId, i) => {
    const p0 = JINGKUN_PONDS[(i * 2) % JINGKUN_PONDS.length]
    const p1 = JINGKUN_PONDS[(i * 2 + 1) % JINGKUN_PONDS.length]
    const letter = String.fromCharCode(65 + i)
    const label = `鲸鲲${letter}`
    return {
      deviceId,
      label,
      deptId: DEPT_ID,
      tenantId: TENANT_ID,
      workshopName: p0.workshopName || WORKSHOP_NAME,
      workshopId: p0.workshopId != null ? p0.workshopId : WORKSHOP_ID,
      probes: [
        {
          idx: 1,
          pondId: p0.pondId,
          pondName: p0.pondName,
          workshopName: p0.workshopName,
          workshopId: p0.workshopId,
          metrics: [
            'do_oxygen_1',
            'do_temp_1',
            'do_oxyper_1',
            'do_nh4_1',
            'lel_level_1',
            'ph_ph_1',
            'orp_orp_1',
            'ntu_ntu_1',
            'TSs_TSs_1',
            'alk_alk_1',
            'hard_hard_1',
            'no3_no3_1',
            'wq_co2_1',
            'tp_tp_1',
            'tn_tn_1'
          ]
        },
        {
          idx: 2,
          pondId: p1.pondId,
          pondName: p1.pondName,
          workshopName: p1.workshopName,
          workshopId: p1.workshopId,
          metrics: ['do_oxygen_2', 'do_temp_2', 'do_oxyper_2', 'do_nh4_2']
        }
      ]
    }
  })
}

function newFid() {
  return crypto.randomUUID().replace(/-/g, '')
}

function metricDisplayName(deviceLabel, metricId) {
  const meta = METRIC_META[metricId] || { name: metricId, unit: '' }
  return `${deviceLabel}_${meta.name}`
}

function metricUnit(metricId) {
  return (METRIC_META[metricId] && METRIC_META[metricId].unit) || ''
}

module.exports = {
  DEFAULT_IDS,
  DEPT_ID,
  TENANT_ID,
  WORKSHOP_NAME,
  WORKSHOP_ID,
  PERSIST_METRICS,
  METRIC_META,
  MAX_PROBES_BY_DEVICE,
  parseDeviceIds,
  jingkunSiteOptsForDevice,
  buildDeviceConfigs,
  newFid,
  metricDisplayName,
  metricUnit
}
