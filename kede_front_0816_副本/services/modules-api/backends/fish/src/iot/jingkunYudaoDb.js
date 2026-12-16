/**
 * 鲸鲲 IoT latest → yudao1.zk_device / zk_device_record / zk_device_properties
 */
const { query, execute, withTransaction } = require('./yudaoClient')
const {
  PERSIST_METRICS,
  buildDeviceConfigs,
  parseDeviceIds,
  newFid,
  metricDisplayName,
  metricUnit,
  DEPT_ID,
  TENANT_ID,
  WORKSHOP_NAME,
  WORKSHOP_ID
} = require('./jingkunDevices')

const CREATOR = 'jingkun-sampler'

function formatTs(ts) {
  const d = new Date(typeof ts === 'number' && ts < 1e12 ? ts * 1000 : ts)
  if (Number.isNaN(d.getTime())) {
    const n = new Date()
    const p = (x) => String(x).padStart(2, '0')
    return `${n.getFullYear()}-${p(n.getMonth() + 1)}-${p(n.getDate())} ${p(n.getHours())}:${p(n.getMinutes())}:${p(n.getSeconds())}`
  }
  const p = (x) => String(x).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

function resolveRecordTime(properties) {
  const now = Date.now()
  let best = 0
  for (const row of properties || []) {
    const t = Number(row && (row.timestamp || row.createTime))
    if (!Number.isFinite(t) || t <= 0) continue
    const ms = t < 1e12 ? t * 1000 : t
    // 设备时钟可能漂移：落在 now±14 天内才采信
    if (Math.abs(ms - now) <= 14 * 24 * 3600 * 1000) {
      if (ms > best) best = ms
    }
  }
  return formatTs(best || now)
}

function indexProperties(properties) {
  const map = Object.create(null)
  for (const row of properties || []) {
    if (!row || row.property == null) continue
    map[String(row.property)] = row
  }
  return map
}

function numValue(row) {
  if (!row) return null
  const v = row.value != null ? row.value : row.formatValue
  if (v == null || v === '') return null
  if (typeof v === 'boolean') return v ? 1 : 0
  const n = Number(v)
  return Number.isFinite(n) ? n : null
}

/** 确保两台设备在 zk_device 有指标行（按 device_sn + device_metric_id） */
async function ensureJingkunDevices() {
  const configs = buildDeviceConfigs()
  const created = []
  for (const cfg of configs) {
    for (const probe of cfg.probes) {
      for (const metricId of probe.metrics) {
        const rows = await query(
          `SELECT id FROM zk_device WHERE deleted=0 AND device_sn=? AND device_metric_id=? LIMIT 1`,
          [cfg.deviceId, metricId]
        )
        if (rows && rows.length) continue
        const name = metricDisplayName(cfg.label, metricId)
        const unit = metricUnit(metricId)
        const wsName = probe.workshopName || cfg.workshopName || WORKSHOP_NAME
        const wsId = probe.workshopId != null ? probe.workshopId : (cfg.workshopId != null ? cfg.workshopId : 0)
        await execute(
          `INSERT INTO zk_device (
            device_name, device_sn, device_metric_id, standard_start, start_computer, standard_end, end_computer,
            rule_status, device_unit, curr_value, workshop_name, workshop_id, user_name, status,
            creator, create_time, updater, update_time, deleted, user_id, dept_id, fid,
            pond_num, pond_name, pond_id, device_type, pond_system_id, pond_system_name, pond_detail_num, tenant_id
          ) VALUES (
            ?, ?, ?, 0, NULL, 0, NULL,
            NULL, ?, 0, ?, ?, '', '1',
            ?, NOW(), ?, NOW(), 0, NULL, ?, ?,
            NULL, ?, ?, '0', NULL, NULL, NULL, ?
          )`,
          [
            name,
            cfg.deviceId,
            metricId,
            unit,
            wsName,
            wsId,
            CREATOR,
            CREATOR,
            cfg.deptId,
            newFid(),
            probe.pondName,
            probe.pondId,
            cfg.tenantId
          ]
        )
        created.push({ deviceId: cfg.deviceId, metricId, pondId: probe.pondId })
      }
    }
  }
  // 已有行（历史挂错部门/车间）对齐到京昆 dept + 生产记录车间，避免监控页白名单滤空
  const realigned = await realignExistingJingkunDevices(configs)
  return {
    devices: configs.map((c) => c.deviceId),
    created: created.length,
    createdRows: created,
    realigned
  }
}

/** 把鲸鲲 SN 的已有 zk_device 行改到 dept=121，并按配置补车间/鱼池 */
async function realignExistingJingkunDevices(configs) {
  const list = configs || buildDeviceConfigs()
  let updated = 0
  for (const cfg of list) {
    for (const probe of cfg.probes) {
      for (const metricId of probe.metrics) {
        const wsName = probe.workshopName || cfg.workshopName || WORKSHOP_NAME
        const wsId = probe.workshopId != null ? probe.workshopId : (cfg.workshopId != null ? cfg.workshopId : WORKSHOP_ID)
        const r = await execute(
          `UPDATE zk_device SET
             dept_id=?, workshop_name=?, workshop_id=?,
             pond_id=?, pond_name=?,
             updater=?, update_time=NOW()
           WHERE deleted=0 AND device_sn=? AND device_metric_id=?
             AND (
               IFNULL(dept_id,0)<>? OR IFNULL(workshop_name,'')<>? OR IFNULL(workshop_id,0)<>?
               OR IFNULL(pond_id,0)<>?
             )`,
          [
            cfg.deptId,
            wsName,
            wsId,
            probe.pondId,
            probe.pondName,
            CREATOR,
            cfg.deviceId,
            metricId,
            cfg.deptId,
            wsName,
            wsId,
            probe.pondId
          ]
        )
        const n = (r && (r.affectedRows != null ? r.affectedRows : r.changedRows)) || 0
        if (n) updated += Number(n)
      }
    }
  }
  // 同 SN 但未在 probe.metrics 里的遗留行：至少改 dept，避免串到门头沟账号
  const sns = parseDeviceIds()
  if (sns.length) {
    const ph = sns.map(() => '?').join(',')
    const r2 = await execute(
      `UPDATE zk_device SET dept_id=?, updater=?, update_time=NOW()
       WHERE deleted=0 AND device_sn IN (${ph}) AND IFNULL(dept_id,0)<>?`,
      [DEPT_ID, CREATOR, ...sns, DEPT_ID]
    )
    const n2 = (r2 && (r2.affectedRows != null ? r2.affectedRows : r2.changedRows)) || 0
    if (n2) updated += Number(n2)
  }
  return updated
}

async function lastRecordTime(deviceId, metricId) {
  const rows = await query(
    `SELECT DATE_FORMAT(record_time,'%Y-%m-%d %H:%i:%s') AS rt
     FROM zk_device_record
     WHERE deleted=0 AND device_id=? AND metric_id=?
     ORDER BY record_time DESC LIMIT 1`,
    [deviceId, metricId]
  )
  return rows && rows[0] ? String(rows[0].rt || '') : ''
}

/**
 * 将一台设备的 latest 写入 yudao1
 * @param {{ deviceId: string, properties: any[], asOf?: string }} latest
 */
async function persistJingkunLatest(latest) {
  const deviceId = String((latest && latest.deviceId) || '')
  if (!deviceId) return { saved: 0, skipped: 0, reason: 'no-device' }

  const props = (latest && latest.properties) || []
  const map = indexProperties(props)
  const recordTime = resolveRecordTime(props)
  const cfg = buildDeviceConfigs().find((c) => c.deviceId === deviceId)
  const deptId = (cfg && cfg.deptId) || DEPT_ID
  const tenantId = (cfg && cfg.tenantId) || TENANT_ID

  let saved = 0
  let skipped = 0
  const metricsWritten = []

  await withTransaction(async (conn) => {
    for (const metricId of PERSIST_METRICS) {
      const v = numValue(map[metricId])
      if (v == null) continue

      const [prevRows] = await conn.execute(
        `SELECT DATE_FORMAT(record_time,'%Y-%m-%d %H:%i:%s') AS rt
         FROM zk_device_record
         WHERE deleted=0 AND device_id=? AND metric_id=?
         ORDER BY record_time DESC LIMIT 1`,
        [deviceId, metricId]
      )
      const prevRt = prevRows && prevRows[0] ? String(prevRows[0].rt || '') : ''
      if (prevRt && prevRt === recordTime) {
        skipped += 1
        continue
      }

      await conn.execute(
        `INSERT INTO zk_device_record (
          device_id, device_type_id, record_time, metric_id, metric_value, data_status,
          raw_data, collection_method, creator, create_time, updater, update_time,
          deleted, user_id, dept_id, fid, tenant_id
        ) VALUES (
          ?, NULL, ?, ?, ?, 1,
          NULL, 'auto', ?, NOW(), ?, NOW(),
          0, NULL, ?, NULL, ?
        )`,
        [deviceId, recordTime, metricId, v, CREATOR, CREATOR, deptId, tenantId]
      )

      await conn.execute(
        `UPDATE zk_device SET curr_value=?, updater=?, update_time=NOW()
         WHERE deleted=0 AND device_sn=? AND device_metric_id=?`,
        [v, CREATOR, deviceId, metricId]
      )

      saved += 1
      metricsWritten.push(metricId)
    }

    // 整包属性快照（可选，便于排障）
    if (saved > 0) {
      const payload = {}
      for (const [k, row] of Object.entries(map)) {
        const v = numValue(row)
        if (v != null) payload[k] = v
        else if (row && row.value != null) payload[k] = row.value
      }
      await conn.execute(
        `INSERT INTO zk_device_properties (
          device_id, device_type_id, record_time, metric_id, metric_value, data_status,
          raw_data, device_properties, imei, firmware_version, latitude, longitude,
          collection_method, creator, create_time, updater, update_time,
          deleted, user_id, dept_id, fid, tenant_id
        ) VALUES (
          ?, NULL, ?, NULL, NULL, 1,
          NULL, CAST(? AS JSON), ?, NULL, NULL, NULL,
          'auto', ?, NOW(), ?, NOW(),
          0, NULL, ?, NULL, ?
        )`,
        [deviceId, recordTime, JSON.stringify(payload), deviceId, CREATOR, CREATOR, deptId, tenantId]
      )
    }
  })

  return {
    deviceId,
    recordTime,
    saved,
    skipped,
    metricsWritten,
    deptId
  }
}

async function sampleAndPersist(getLatestFn, deviceId) {
  const latest = await getLatestFn(deviceId)
  return persistJingkunLatest(latest)
}

module.exports = {
  ensureJingkunDevices,
  persistJingkunLatest,
  sampleAndPersist,
  lastRecordTime,
  resolveRecordTime
}
