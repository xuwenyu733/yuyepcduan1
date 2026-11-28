const path = require('path')
const { config } = require('./config')
const { createPmisClient } = require(path.join(__dirname, '..', '..', '..', '..', 'src', 'pmisTransport'))

module.exports = createPmisClient(config, 'fish-disease-backend/1.0')
