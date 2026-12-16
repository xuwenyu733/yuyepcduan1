/**
 * yudao1 MySQL（鲸鲲/京昆业务库）直连，供 IoT 采样写入 zk_device_record
 */
const mysql = require('mysql2/promise')

const cfg = {
  host: process.env.YUDAO_MYSQL_HOST || '127.0.0.1',
  port: Number(process.env.YUDAO_MYSQL_PORT || 3306),
  user: process.env.YUDAO_MYSQL_USER || 'root',
  password: process.env.YUDAO_MYSQL_PASSWORD || '123456',
  database: process.env.YUDAO_MYSQL_DATABASE || 'yudao1',
  waitForConnections: true,
  connectionLimit: Number(process.env.YUDAO_MYSQL_POOL || 4),
  timezone: '+08:00',
  dateStrings: true
}

let pool = null

function getPool() {
  if (!pool) {
    pool = mysql.createPool(cfg)
  }
  return pool
}

async function query(sql, params = []) {
  const [rows] = await getPool().execute(sql, params)
  return rows
}

async function execute(sql, params = []) {
  const [result] = await getPool().execute(sql, params)
  return result
}

async function withTransaction(fn) {
  const conn = await getPool().getConnection()
  try {
    await conn.beginTransaction()
    const result = await fn(conn)
    await conn.commit()
    return result
  } catch (err) {
    try {
      await conn.rollback()
    } catch (_) {
      /* ignore */
    }
    throw err
  } finally {
    conn.release()
  }
}

function getConfig() {
  return {
    host: cfg.host,
    port: cfg.port,
    database: cfg.database,
    user: cfg.user
  }
}

module.exports = {
  getPool,
  query,
  execute,
  withTransaction,
  getConfig
}
