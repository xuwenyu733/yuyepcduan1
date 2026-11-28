const local = require('./store')
const pmisStore = require('../pmis/store')
const { isEnabled } = require('../pmis/config')

const PMIS_METHODS = new Set(Object.keys(pmisStore))

function wrap(name) {
  return async (...args) => {
    if (isEnabled() && PMIS_METHODS.has(name)) {
      try {
        return await pmisStore[name](...args)
      } catch (err) {
        console.warn(`[flavor/pmis] ${name} failed, fallback local:`, (err && err.message) || err)
        if (typeof local[name] === 'function') {
          return local[name](...args)
        }
        throw err
      }
    }
    return local[name](...args)
  }
}

const api = {}
for (const name of Object.keys(local)) {
  if (typeof local[name] === 'function') api[name] = wrap(name)
}
api.isPmisEnabled = isEnabled

module.exports = api
