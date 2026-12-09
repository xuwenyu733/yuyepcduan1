/**
 * 站内信轻重缓急：紧急 / 优先 / 日常
 * 对应《渔业页面分布》通知：分栏分类 + 不同提示音
 */

export const NOTIFY_URGENCY = {
  URGENT: 'urgent',     // 紧急
  PRIORITY: 'priority', // 优先
  NORMAL: 'normal',     // 日常
}

export const NOTIFY_URGENCY_OPTIONS = [
  { value: NOTIFY_URGENCY.URGENT, label: '紧急', type: 'danger' },
  { value: NOTIFY_URGENCY.PRIORITY, label: '优先', type: 'warning' },
  { value: NOTIFY_URGENCY.NORMAL, label: '日常', type: 'info' },
]

export function getUrgencyLabel(level) {
  const hit = NOTIFY_URGENCY_OPTIONS.find(o => o.value === level)
  return hit ? hit.label : '日常'
}

export function getUrgencyTagType(level) {
  const hit = NOTIFY_URGENCY_OPTIONS.find(o => o.value === level)
  return hit ? hit.type : 'info'
}

/**
 * 从消息字段推断轻重缓急
 * 优先读后端字段，其次模板类型，再次内容关键词
 */
export function resolveNotifyUrgency(row = {}) {
  const raw = row.urgency || row.priority || row.level || row.dangerRating || row.templateUrgency
  if (raw != null && raw !== '') {
    const s = String(raw).toLowerCase()
    if (['urgent', 'emergency', 'critical', '1', '紧急', '高'].includes(s)) return NOTIFY_URGENCY.URGENT
    if (['priority', 'high', 'warn', 'warning', '2', '优先', '中'].includes(s)) return NOTIFY_URGENCY.PRIORITY
    if (['normal', 'low', 'daily', '3', '日常', '普通', '低'].includes(s)) return NOTIFY_URGENCY.NORMAL
  }

  // 模板类型常见：1 通知 / 2 公告；也可按编码关键字
  const type = row.templateType != null ? String(row.templateType) : ''
  const code = String(row.templateCode || row.code || '').toLowerCase()
  const text = `${row.templateNickname || ''} ${row.templateContent || row.content || row.title || ''}`

  if (/紧急|告警|报警|超限|严重|critical|urgent|alarm/i.test(text) || /urgent|alarm|critical/.test(code)) {
    return NOTIFY_URGENCY.URGENT
  }
  if (/优先|预警|注意|逾期|超时|考核|待评|priority|warn/i.test(text) || /priority|warn|oa.?eval|evaluation/.test(code)) {
    return NOTIFY_URGENCY.PRIORITY
  }
  // 类型字典值若本身带语义
  if (type === '1' && /通知/.test(text) === false) {
    // 保持默认可
  }
  return NOTIFY_URGENCY.NORMAL
}

export function enrichNotifyList(list = []) {
  return (list || []).map(row => {
    const targetUrl = resolveNotifyTargetUrl(row)
    const categoryLabel = resolveNotifyCategoryLabel(row)
    return Object.assign({}, row, {
      urgencyLevel: resolveNotifyUrgency(row),
      targetUrl,
      categoryLabel,
    })
  })
}

export function resolveNotifyCategoryLabel(row = {}) {
  if (row.categoryLabel) return row.categoryLabel
  const text = `${row.templateNickname || ''} ${row.templateContent || row.content || row.title || ''}`
  if (/巡检|巡查|点检/.test(text)) return '巡检任务'
  if (/投喂|喂料|饲喂/.test(text)) return '投喂任务'
  if (/审批|审核|离职|转正|请假|申请/.test(text)) return '待办审批'
  if (/水质|溶氧|溶解氧|氨氮|浊度|水温/.test(text) && /警|超限|异常/.test(text)) return '水质报警'
  if (/设备|离线|电流|电压|功率/.test(text) && /警|超限|异常/.test(text)) return '设备报警'
  if (/告警|报警|预警/.test(text)) return '异常报警'
  if (/任务|计划/.test(text)) return '下发任务'
  if (String(row.templateType) === '1') return '通知公告'
  return '系统通知'
}

export function getNotifyCategoryTagType(label = '') {
  const s = String(label)
  if (s.includes('报警') || s.includes('告警')) return 'danger'
  if (s.includes('审批')) return 'warning'
  if (s.includes('巡检') || s.includes('投喂') || s.includes('任务')) return 'primary'
  return 'info'
}

export function resolveNotifyTargetUrl(row = {}) {
  const direct = String(row.targetUrl || row.noticeUrl || '').trim()
  if (direct) return direct
  const text = `${row.templateCode || ''} ${row.templateContent || row.content || row.title || ''}`
  if (/报警|告警|超限|溶氧|氨氮/.test(text)) return '/alert_monitor'
  if (/离职/.test(text)) return '/hr/leave-apply'
  if (/转正/.test(text)) return '/hr/transfer-apply'
  if (/请假/.test(text)) return '/apply/zk-askfor-leave'
  if (/采购|库存/.test(text)) return '/apply/purchase-order'
  if (/用药/.test(text)) return '/apply/use-medicine-apply'
  if (/审批|审核/.test(text)) return '/apply/todo'
  if (/巡检|投喂|任务/.test(text)) return '/task/zk-task'
  if (/计划/.test(text)) return '/mission_planning'
  if (/考核|评分/.test(text)) return '/oaManager/userRating'
  return '/user/notify-message'
}

const LOCAL_DISMISSED_MISSION_KEY = 'kede:notify:dismissed_mission_v1'

export function markLocalMissionNotifyRead(keys = []) {
  try {
    if (typeof localStorage === 'undefined') return
    const cur = JSON.parse(localStorage.getItem(LOCAL_DISMISSED_MISSION_KEY) || '[]') || []
    const set = new Set(Array.isArray(cur) ? cur : [])
    ;(keys || []).forEach(k => { if (k) set.add(String(k)) })
    localStorage.setItem(LOCAL_DISMISSED_MISSION_KEY, JSON.stringify(Array.from(set).slice(-500)))
  } catch (e) { /* ignore */ }
}

function getDismissedLocalMissionSet() {
  try {
    if (typeof localStorage === 'undefined') return new Set()
    const cur = JSON.parse(localStorage.getItem(LOCAL_DISMISSED_MISSION_KEY) || '[]') || []
    return new Set(Array.isArray(cur) ? cur : [])
  } catch (e) {
    return new Set()
  }
}

/**
 * 补充前端协同「任务与计划」（MissionPlanning）中下发给当前部门/用户的巡检、投喂、延期审批任务
 */
export function collectLocalMissionNotifications(userInfo = {}, includeRead = false) {
  try {
    if (typeof localStorage === 'undefined') return []
    const deptId = userInfo.deptId != null ? String(userInfo.deptId) : null
    const dismissed = getDismissedLocalMissionSet()
    const rawTasks = []

    // 1. MissionPlanning 缓存
    const cacheKeys = []
    if (deptId) cacheKeys.push(`kede_mission_tasks_cache_v8:d:${deptId}`)
    for (let i = 0; i < localStorage.length; i++) {
      const k = localStorage.key(i)
      if (k && k.indexOf('kede_mission_tasks_cache_v8:d:') === 0 && !cacheKeys.includes(k) && k.indexOf(':denied') === -1) {
        if (!deptId) cacheKeys.push(k)
      }
    }
    cacheKeys.forEach(k => {
      try {
        const parsed = JSON.parse(localStorage.getItem(k) || 'null')
        const arr = (parsed && (parsed.tasks || parsed.list || parsed.data)) || (Array.isArray(parsed) ? parsed : [])
        if (Array.isArray(arr)) rawTasks.push(...arr)
      } catch (e) { /* ignore */ }
    })

    // 2. taskPlan 本地任务
    try {
      const manual = JSON.parse(localStorage.getItem('kede_task_plan_v1') || '[]')
      if (Array.isArray(manual)) rawTasks.push(...manual)
    } catch (e) { /* ignore */ }

    const seen = new Set()
    const result = []
    rawTasks.forEach(t => {
      if (!t || typeof t !== 'object') return
      const status = String(t.status || t.task_status || '').toLowerCase()
      if (['completed', 'done', 'cancelled', 'canceled', '已完成', '已取消', '3'].includes(status)) return
      if (deptId && t.department_id != null && String(t.department_id) !== '' && String(t.department_id) !== deptId) {
        return
      }
      const id = t.id || t.Id || t.task_code || t.code || t.title || t.task_name
      if (!id) return
      const notifyKey = `MISSION:${id}`
      if (seen.has(notifyKey)) return
      seen.add(notifyKey)
      const isRead = dismissed.has(notifyKey)
      if (!includeRead && isRead) return

      const title = String(t.title || t.task_name || t.name || '协同计划任务').trim()
      const catText = `${t.category || t.task_type || ''} ${title} ${t.description || t.content || ''}`
      let categoryLabel = '下发任务'
      if (/延期|审批|审核/.test(catText)) categoryLabel = '待办审批'
      else if (/投喂|喂料|饲喂|饵料/.test(catText)) categoryLabel = '投喂任务'
      else if (/巡检|巡查|点检/.test(catText)) categoryLabel = '巡检任务'

      const sender = String(t.creator_name || t.publisher || t.assigner || '任务与计划').trim() || '任务与计划'
      const prio = String(t.priority || t.level || '').toLowerCase()
      const urgency = /urgent|紧急|高/.test(prio) ? NOTIFY_URGENCY.URGENT : NOTIFY_URGENCY.PRIORITY
      const ts = t.created_at || t.createTime || t.create_time || t.start_date || Date.now()
      const parsedTs = typeof ts === 'number' ? ts : (Date.parse(String(ts).replace(/-/g, '/')) || Date.now())

      result.push({
        id: notifyKey,
        notifyKey,
        sourceType: 'mission',
        categoryLabel,
        templateNickname: sender,
        templateContent: `【${categoryLabel}】${title}`,
        templateType: 1,
        urgency,
        urgencyLevel: urgency,
        readStatus: isRead,
        createTime: parsedTs,
        noticeUrl: '/mission_planning',
        targetUrl: '/mission_planning',
      })
    })
    return result.slice(0, 15)
  } catch (e) {
    return []
  }
}

export function navigateToNotifyTarget(router, row = {}) {
  if (!router) return
  const rawUrl = resolveNotifyTargetUrl(row)
  if (!rawUrl) return
  const qIdx = rawUrl.indexOf('?')
  if (qIdx === -1) {
    router.push({ path: rawUrl }).catch(() => {})
    return
  }
  const path = rawUrl.slice(0, qIdx) || '/'
  const qs = rawUrl.slice(qIdx + 1)
  const query = {}
  qs.split('&').forEach(pair => {
    if (!pair) return
    const eq = pair.indexOf('=')
    if (eq === -1) {
      query[decodeURIComponent(pair)] = ''
    } else {
      const k = decodeURIComponent(pair.slice(0, eq))
      const v = decodeURIComponent(pair.slice(eq + 1))
      query[k] = v
    }
  })
  router.push({ path, query }).catch(() => {})
}

export function filterByUrgency(list, level) {
  if (!level || level === 'all') return list || []
  return (list || []).filter(row => (row.urgencyLevel || resolveNotifyUrgency(row)) === level)
}

export function countByUrgency(list = []) {
  const enriched = enrichNotifyList(list)
  return {
    all: enriched.length,
    urgent: enriched.filter(r => r.urgencyLevel === NOTIFY_URGENCY.URGENT).length,
    priority: enriched.filter(r => r.urgencyLevel === NOTIFY_URGENCY.PRIORITY).length,
    normal: enriched.filter(r => r.urgencyLevel === NOTIFY_URGENCY.NORMAL).length,
  }
}

let audioCtx = null
function getAudioCtx() {
  if (typeof window === 'undefined') return null
  const Ctx = window.AudioContext || window.webkitAudioContext
  if (!Ctx) return null
  if (!audioCtx) audioCtx = new Ctx()
  if (audioCtx.state === 'suspended') {
    audioCtx.resume().catch(() => {})
  }
  return audioCtx
}

function beep(ctx, { freq = 880, duration = 0.18, type = 'sine', gain = 0.08, startAt = 0 }) {
  const osc = ctx.createOscillator()
  const g = ctx.createGain()
  osc.type = type
  osc.frequency.value = freq
  g.gain.value = gain
  osc.connect(g)
  g.connect(ctx.destination)
  const t0 = ctx.currentTime + startAt
  g.gain.setValueAtTime(gain, t0)
  g.gain.exponentialRampToValueAtTime(0.001, t0 + duration)
  osc.start(t0)
  osc.stop(t0 + duration + 0.02)
}

/** 按轻重缓急播放不同提示音 */
export function playNotifySound(level = NOTIFY_URGENCY.NORMAL) {
  try {
    const ctx = getAudioCtx()
    if (!ctx) return
    if (level === NOTIFY_URGENCY.URGENT) {
      // 急促三声高音
      beep(ctx, { freq: 980, duration: 0.12, type: 'square', gain: 0.09, startAt: 0 })
      beep(ctx, { freq: 980, duration: 0.12, type: 'square', gain: 0.09, startAt: 0.16 })
      beep(ctx, { freq: 1200, duration: 0.18, type: 'square', gain: 0.1, startAt: 0.32 })
    } else if (level === NOTIFY_URGENCY.PRIORITY) {
      // 两声中音
      beep(ctx, { freq: 740, duration: 0.16, type: 'triangle', gain: 0.08, startAt: 0 })
      beep(ctx, { freq: 880, duration: 0.2, type: 'triangle', gain: 0.08, startAt: 0.22 })
    } else {
      // 轻柔一声
      beep(ctx, { freq: 620, duration: 0.22, type: 'sine', gain: 0.06, startAt: 0 })
    }
  } catch (e) {
    console.warn('playNotifySound failed', e)
  }
}

/** 取列表中最高紧急度 */
export function maxUrgency(list = []) {
  const levels = enrichNotifyList(list).map(r => r.urgencyLevel)
  if (levels.includes(NOTIFY_URGENCY.URGENT)) return NOTIFY_URGENCY.URGENT
  if (levels.includes(NOTIFY_URGENCY.PRIORITY)) return NOTIFY_URGENCY.PRIORITY
  return NOTIFY_URGENCY.NORMAL
}
