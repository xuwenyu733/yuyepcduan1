/**
 * PMIS 库 datong MySQL 直连（与 Tomcat JSP 同库同表）
 * Tomcat/JSP 不稳时，水质采样读写仍可落到 realtime/history
 */
const mysql = require('mysql2/promise')

const cfg = {
  host: process.env.DATONG_MYSQL_HOST || process.env.YUDAO_MYSQL_HOST || '127.0.0.1',
  port: Number(process.env.DATONG_MYSQL_PORT || process.env.YUDAO_MYSQL_PORT || 3306),
  user: process.env.DATONG_MYSQL_USER || process.env.YUDAO_MYSQL_USER || 'root',
  password: process.env.DATONG_MYSQL_PASSWORD || process.env.YUDAO_MYSQL_PASSWORD || '123456',
  database: process.env.DATONG_MYSQL_DATABASE || 'datong',
  waitForConnections: true,
  connectionLimit: Number(process.env.DATONG_MYSQL_POOL || 6),
  timezone: '+08:00',
  dateStrings: true
}

let pool = null

function getPool() {
  if (!pool) pool = mysql.createPool(cfg)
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

module.exports = { getPool, query, execute, cfg }
