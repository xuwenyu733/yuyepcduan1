const local = require('./thresholds')
const pmisStore = require('../pmis/store')
const { isEnabled } = require('../pmis/config')

const PMIS_METHODS = new Set(Object.keys(pmisStore))

function wrap(name) {
  return async (...args) => {
    if (isEnabled() && PMIS_METHODS.has(name)) {
      try {
        return await pmisStore[name](...args)
      } catch (err) {
        console.warn(`[threshold/pmis] ${name} failed, fallback local:`, (err && err.message) || err)
        if (typeof local[name] === 'function') {
          return local[name](...args)
        }
        throw err
      }
    }
    const fn = local[name]
    if (typeof fn !== 'function') {
      throw new Error(`本地 store 无方法: ${name}`)
    }
    return fn(...args)
  }
}

const api = {}
for (const name of Object.keys(local)) {
  if (typeof local[name] === 'function') api[name] = wrap(name)
}

// PMIS 专有方法（本地无实现时补齐 stub，异常同样兜底避免 500）
;['listExistingThresholds', 'listAiAlarms', 'createAiAlarm', 'ackAiAlarm', 'ensureAiAlarmMock'].forEach(
  name => {
    if (!api[name]) {
      api[name] = async (...args) => {
        if (isEnabled() && PMIS_METHODS.has(name)) {
          try {
            return await pmisStore[name](...args)
          } catch (err) {
            console.warn(`[threshold/pmis] ${name} failed, fallback stub:`, (err && err.message) || err)
          }
        }
        if (name === 'listExistingThresholds' || name === 'listAiAlarms') return []
        if (name === 'ackAiAlarm') return null
        return {
          id: `LOCAL-${Date.now()}`,
          isMock: true,
          alarmStatus: 'open',
          ...(args[0] || {})
        }
      }
    }
  }
)

api.isPmisEnabled = isEnabled

module.exports = api
