const path = require('path')
const { config } = require('./config')
const { createPmisClient } = require(path.join(__dirname, '..', '..', '..', '..', 'src', 'pmisTransport'))

module.exports = createPmisClient(config, 'flavor-backend/1.0')
