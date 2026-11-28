import request from '@/utils/request_jidi'

export function createLeaveApply(data) {
  return request({ url: '/fish/leave-apply/create', method: 'post', data })
}

export function updateLeaveApply(data) {
  return request({ url: '/fish/leave-apply/update', method: 'put', data })
}

export function deleteLeaveApply(id) {
  return request({ url: '/fish/leave-apply/delete?id=' + id, method: 'delete' })
}

export function getLeaveApply(id) {
  return request({ url: '/fish/leave-apply/get?id=' + id, method: 'get' })
}

export function getLeaveApplyPage(query) {
  return request({ url: '/fish/leave-apply/page', method: 'get', params: query })
}

export function approveLeaveApply(data) {
  return request({ url: '/fish/leave-apply/approve', method: 'put', data })
}
