/**
 * 3D 数字孪生用的现场设备实时表（datong.test_table_twin_device_realtime）
 * -----------------------------------------------------------------------------
 * 采样器每轮拉 hflrwl latest 后，把其中的测点（数值 + 开关量）UPSERT 进这张表；
 * 3D 遥测路由 /api/telemetry 只从这张表读（方案 A：接口只读 PC 的 MySQL 库）。
 *
 * 表结构：property 唯一，value 存字符串（数值原样、布尔存 true/false），
 * as_of 记录网关上报时间。
 */
const datong = require('./datongClient')

const TABLE = 'test_table_twin_device_realtime'

function isMeaningful(prop, value) {
  if (!prop || !/^[A-Za-z0-9_]+$/.test(prop)) return false
  if (prop.startsWith('__sys_')) return false // 阈值/定时 JSON，不是测点
  if (value === null || value === undefined) return false
  if (typeof value === 'object') return false // 数组/对象（如 WLD_data_1）
  const s = String(value).trim()
  if (s === '' || s.length > 255) return false
  return true
}

/**
 * 把 hflrwl latest 的 properties 写入/更新表。返回 { saved, skipped }。
 * 幂等：同一 property 一直更新 value/as_of。
 */
async function persistProps(latest) {
  const props = (latest && latest.properties) || []
  if (!props.length) return { saved: 0, skipped: 0 }
  const asOf = String((latest && latest.asOf) || '').slice(0, 40)
  let saved = 0
  let skipped = 0
  for (const p of props) {
    const prop = String((p && p.property) || '').trim()
    const value = p && p.value
    if (!isMeaningful(prop, value)) { skipped += 1; continue }
    const name = String((p && p.propertyName) || '').slice(0, 100)
    await datong.query(
      `INSERT INTO ${TABLE} (property, property_name, value, as_of, isDel)
       VALUES (?, ?, ?, ?, 0)
       ON DUPLICATE KEY UPDATE
         property_name = VALUES(property_name),
         value = VALUES(value),
         as_of = VALUES(as_of),
         isDel = 0`,
      [prop, name, String(value).trim(), asOf]
    )
    saved += 1
  }
  return { saved, skipped }
}

/** 读取全部当前测点：Map<property, value>（value 为字符串） */
async function loadLatestProps() {
  const rows = await datong.query(`SELECT property, value FROM ${TABLE} WHERE isDel = 0`)
  const map = new Map()
  for (const r of rows || []) {
    const prop = String(r.property || '').trim()
    if (prop) map.set(prop, r.value == null ? '' : String(r.value))
  }
  return map
}

module.exports = { TABLE, persistProps, loadLatestProps }
