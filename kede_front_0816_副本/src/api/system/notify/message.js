import request from '@/utils/request'
import qs from 'qs'

// 获得我的站内信分页
export function getNotifyMessagePage(query) {
  return request({
    url: '/system/notify-message/page',
    method: 'get',
    params: query
  })
}

// 获得我的站内信分页
export function getMyNotifyMessagePage(query) {
  return request({
    url: '/system/notify-message/my-page',
    method: 'get',
    params: query
  })
}

// 批量标记已读
export function updateNotifyMessageRead(ids) {
  return request({
    url: '/system/notify-message/update-read?' + qs.stringify({ids: ids}, { indices: false }),
    method: 'put'
  })
}

// 标记所有站内信为已读
export function updateAllNotifyMessageRead() {
  return request({
    url: '/system/notify-message/update-all-read',
    method: 'put'
  })
}

// 获取当前用户的最新站内信列表（轮询/角标用，超时静默）
export function getUnreadNotifyMessageList() {
  return request({
    url: '/system/notify-message/get-unread-list',
    method: 'get',
    silent: true
  })
}

// 获得当前用户的未读站内信数量（轮询用，超时静默）
export function getUnreadNotifyMessageCount() {
  return request({
    url: '/system/notify-message/get-unread-count',
    method: 'get',
    silent: true
  })
}

// 统一通知中心：聚合未读列表（站内信 + 上级下发巡检/投喂任务 + 待审批事项 + 各项报警）
export function getAggregatedUnreadNotifyList(size = 50) {
  return request({
    url: '/fish/notify-center/unread-list',
    method: 'get',
    params: { size },
    silent: true
  })
}

// 统一通知中心：聚合未读数量
export function getAggregatedUnreadNotifyCount() {
  return request({
    url: '/fish/notify-center/unread-count',
    method: 'get',
    silent: true
  })
}

// 统一通知中心：我的通知分页
export function getAggregatedMyNotifyPage(query) {
  return request({
    url: '/fish/notify-center/my-page',
    method: 'get',
    params: query
  })
}

// 统一通知中心：标记单条或多条通知已读（兼容 notifyKeys 与站内信 ids）
export function markNotifyCenterRead(payload = {}) {
  return request({
    url: '/fish/notify-center/mark-read',
    method: 'put',
    data: payload
  })
}

// 统一通知中心：全部标记已读
export function markAllNotifyCenterRead() {
  return request({
    url: '/fish/notify-center/mark-all-read',
    method: 'put'
  })
}
