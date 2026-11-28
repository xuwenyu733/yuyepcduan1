import request from '@/utils/request_jidi'

export function createTransferApply(data) {
  return request({ url: '/fish/transfer-apply/create', method: 'post', data })
}

export function updateTransferApply(data) {
  return request({ url: '/fish/transfer-apply/update', method: 'put', data })
}

export function deleteTransferApply(id) {
  return request({ url: '/fish/transfer-apply/delete?id=' + id, method: 'delete' })
}

export function getTransferApply(id) {
  return request({ url: '/fish/transfer-apply/get?id=' + id, method: 'get' })
}

export function getTransferApplyPage(query) {
  return request({ url: '/fish/transfer-apply/page', method: 'get', params: query })
}

export function approveTransferApply(data) {
  return request({ url: '/fish/transfer-apply/approve', method: 'put', data })
}
