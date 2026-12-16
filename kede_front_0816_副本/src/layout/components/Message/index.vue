<template>
  <div class="notify-message-wrap">
    <el-popover
      v-model="popoverVisible"
      placement="bottom"
      width="760"
      trigger="click"
      popper-class="notify-message-popper"
      @show="onPopoverShow"
    >
      <el-badge slot="reference" :value="unreadCount || undefined" :hidden="!unreadCount" :max="99" type="danger">
        <svg-icon icon-class="message" class="notify-bell" />
      </el-badge>

      <div class="notify-panel">
        <div class="notify-panel__head">
          <span class="notify-panel__title">通知</span>
          <span class="notify-panel__tip">{{ unreadCount > list.length ? "此处预览最近 " + list.length + " 条，可点下方查看全部" : "点击条目直接跳转处理" }}</span>
        </div>

        <el-tabs v-model="activeTab" class="notify-tabs" @tab-click="onTabClick">
          <el-tab-pane name="all">
            <span slot="label">全部 <el-badge :value="counts.all || undefined" :hidden="!counts.all" class="tab-badge" /></span>
          </el-tab-pane>
          <el-tab-pane name="urgent">
            <span slot="label"><i class="urgency-dot urgent" />紧急 <el-badge :value="counts.urgent || undefined" :hidden="!counts.urgent" type="danger" class="tab-badge" /></span>
          </el-tab-pane>
          <el-tab-pane name="priority">
            <span slot="label"><i class="urgency-dot priority" />优先 <el-badge :value="counts.priority || undefined" :hidden="!counts.priority" type="warning" class="tab-badge" /></span>
          </el-tab-pane>
          <el-tab-pane name="normal">
            <span slot="label"><i class="urgency-dot normal" />日常 <el-badge :value="counts.normal || undefined" :hidden="!counts.normal" type="info" class="tab-badge" /></span>
          </el-tab-pane>
        </el-tabs>

        <el-table
          v-loading="loading"
          :data="filteredList"
          size="mini"
          max-height="360"
          empty-text="暂无未读通知"
          row-class-name="notify-clickable-row"
          @row-click="handleRowClick"
        >
          <el-table-column label="缓急" width="66" align="center">
            <template v-slot="scope">
              <el-tag size="mini" :type="getUrgencyTagType(scope.row.urgencyLevel)" effect="dark">
                {{ getUrgencyLabel(scope.row.urgencyLevel) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column width="96" property="templateNickname" label="来源/发送人" show-overflow-tooltip />
          <el-table-column width="146" property="createTime" label="发送时间">
            <template v-slot="scope">
              <span>{{ parseTime(scope.row.createTime) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="类型" align="center" prop="categoryLabel" width="88">
            <template v-slot="scope">
              <el-tag v-if="scope.row.categoryLabel" size="mini" :type="getNotifyCategoryTagType(scope.row.categoryLabel)" effect="plain">
                {{ scope.row.categoryLabel }}
              </el-tag>
              <dict-tag v-else :type="DICT_TYPE.SYSTEM_NOTIFY_TEMPLATE_TYPE" :value="scope.row.templateType" />
            </template>
          </el-table-column>
          <el-table-column property="templateContent" label="内容" min-width="210" show-overflow-tooltip />
          <el-table-column label="操作" width="66" align="center">
            <template v-slot="scope">
              <el-button type="text" size="mini" class="notify-jump-btn" @click.stop="handleRowClick(scope.row)">前往</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="notify-panel__foot">
          <div>
            <el-button type="text" size="mini" @click="previewSound">试听提示音</el-button>
            <el-button v-if="list.length" type="text" size="mini" @click="handleMarkAllRead">全部已读</el-button>
          </div>
          <el-button type="primary" size="mini" @click="goMyList">查看全部</el-button>
        </div>
      </div>
    </el-popover>
  </div>
</template>

<script>
import {
  getUnreadNotifyMessageCount,
  getUnreadNotifyMessageList,
  getAggregatedUnreadNotifyList,
  getAggregatedUnreadNotifyCount,
  markNotifyCenterRead,
  markAllNotifyCenterRead,
} from "@/api/system/notify/message";
import { UserInfoKey } from "@/utils/constants";
import Push from "push.js";
import {
  enrichNotifyList,
  filterByUrgency,
  countByUrgency,
  playNotifySound,
  maxUrgency,
  getUrgencyLabel,
  getUrgencyTagType,
  getNotifyCategoryTagType,
  collectLocalMissionNotifications,
  markLocalMissionNotifyRead,
  navigateToNotifyTarget,
} from "@/utils/notifyUrgency";

export default {
  name: 'NotifyMessage',
  data() {
    return {
      popoverVisible: false,
      userInfo: {},
      loading: false,
      list: [],
      unreadCount: 0,
      lastUnreadCount: 0,
      activeTab: 'all',
      soundEnabled: true,
    }
  },
  computed: {
    socketMsgs() {
      try {
        return this.$socketPublic && this.$socketPublic.state ? this.$socketPublic.state.msg : null
      } catch (e) {
        return null
      }
    },
    filteredList() {
      return filterByUrgency(this.list, this.activeTab)
    },
    counts() {
      return countByUrgency(this.list)
    },
  },
  watch: {
    socketMsgs: {
      handler(msg) {
        if (msg) this.handlerMsg(msg);
      }
    }
  },
  created() {
    try {
      this.userInfo = JSON.parse(localStorage.getItem(UserInfoKey) || '{}') || {}
    } catch (e) {
      this.userInfo = {}
    }
    this.$root.$on('notify-read-changed', this.onReadChanged)
    this.getUnreadCount()
    try { this.initWebSocket(); } catch (e) { console.warn('notify websocket init failed', e) }
    try {
      if (Push && Push.Permission && typeof Push.Permission.request === 'function') {
        // 浏览器拒绝桌面通知时 Push.js 会 reject(undefined)，必须接住 Promise
        Promise.resolve(Push.Permission.request()).catch(() => {})
      }
    } catch (e) {}
    this._pollTimer = setInterval(() => {
      this.getUnreadCount(true)
    }, 1000 * 60 * 2)
  },
  beforeDestroy() {
    this.$root.$off('notify-read-changed', this.onReadChanged)
    if (this._pollTimer) clearInterval(this._pollTimer)
  },
  methods: {
    getUrgencyLabel,
    getUrgencyTagType,
    getNotifyCategoryTagType,
    onReadChanged() {
      if (this.popoverVisible) this.getList()
      else this.getUnreadCount(false)
    },
    onPopoverShow() {
      this.getList(false)
    },
    onTabClick() {
      // tabs 仅前端过滤
    },
    mergeWithLocalMission(remoteRows) {
      const enrichedRemote = enrichNotifyList(remoteRows || [])
      const localMission = enrichNotifyList(collectLocalMissionNotifications(this.userInfo, false))
      if (!localMission.length) return enrichedRemote
      const seen = new Set(enrichedRemote.map(r => String(r.templateContent || '').trim()))
      const merged = enrichedRemote.slice()
      localMission.forEach(item => {
        const txt = String(item.templateContent || '').trim()
        if (txt && !seen.has(txt)) {
          seen.add(txt)
          merged.push(item)
        }
      })
      return merged
    },
    handleRowClick(row) {
      if (!row) return
      this.popoverVisible = false
      const key = row.notifyKey || (row.id != null ? `MSG:${row.id}` : '')
      if (row.sourceType === 'mission' && key) {
        markLocalMissionNotifyRead([key])
      } else if (key) {
        markNotifyCenterRead({
          notifyKeys: [String(key)],
          ids: typeof row.id === 'number' && row.sourceType === 'station' ? [row.id] : []
        }).catch(() => {})
      }
      this.list = (this.list || []).filter(item => (item.notifyKey || item.id) !== (row.notifyKey || row.id))
      this.unreadCount = Math.max(0, this.unreadCount - 1)
      this.lastUnreadCount = this.unreadCount
      navigateToNotifyTarget(this.$router, row)
    },
    handleMarkAllRead() {
      const missionKeys = (this.list || []).filter(r => r.sourceType === 'mission').map(r => r.notifyKey)
      if (missionKeys.length) markLocalMissionNotifyRead(missionKeys)
      markAllNotifyCenterRead().then(() => {
        this.list = []
        this.unreadCount = 0
        this.lastUnreadCount = 0
        this.$message.success('已全部标记为已读')
      }).catch(() => { this.getUnreadCount(false) })
    },
    previewSound() {
      const map = { all: 'urgent', urgent: 'urgent', priority: 'priority', normal: 'normal' }
      playNotifySound(map[this.activeTab] || 'normal')
      this.$message.success(`已播放「${getUrgencyLabel(map[this.activeTab] || 'normal')}」提示音`)
    },
    myHandleMsg(msg) {
      if (!msg) return false;
      let param
      try {
        param = typeof msg === 'string' ? JSON.parse(msg) : msg
      } catch (e) {
        return false
      }
      if (!param || typeof param !== 'object') return false
      let flag = false;
      if ("PAGE_TO" == param.operateKey) {
        let t1 = this.my_common.judgeOperateUrl(param.targetPath) ? "无需跳转，当前页面就是目标页面。" : "已经成功跳转到对应页面。";
        this.page_to(param.targetPath);
        flag = true;
        let replyParam = { "uid": this.userInfo.userId, "receiveMsg": t1, "isSyncMsg": true };
        this.$socketPublic.dispatch("sendMsg", JSON.stringify(replyParam));
      } else if (param.targetPageName && param.operateKey && !this.my_common.judgeOperateUrl(param.targetPath) && "ADD_DATA" == param.operateKey) {
        this.$router.push({
          name: `${param.targetPageName}`,
          params: { "socketParam": JSON.stringify(param) },
          query: {},
        });
        flag = true;
      } else if ("SURE_ADD" == param.operateKey && !this.my_common.judgeOperateUrl(param.targetPath)) {
        let replyParam = { "uid": this.userInfo.userId, "receiveMsg": "作为助手你还没有调用工具'add2'。", "isSyncMsg": true };
        this.$socketPublic.dispatch("sendMsg", JSON.stringify(replyParam));
      } else if (param.notify || param.templateContent || param.content) {
        // 实时通知：弹层刷新 + 按缓急播音
        this.onRealtimeNotify(param)
        flag = true
      }
      return flag;
    },
    onRealtimeNotify(param) {
      const row = enrichNotifyList([{
        templateContent: param.templateContent || param.content || param.msg || '',
        templateNickname: param.templateNickname || param.from || '系统',
        templateType: param.templateType,
        urgency: param.urgency || param.priority || param.level,
        createTime: Date.now(),
      }])[0]
      if (this.soundEnabled) playNotifySound(row.urgencyLevel)
      try {
        Push.create(getUrgencyLabel(row.urgencyLevel) + '通知', {
          body: row.templateContent,
          timeout: 5000,
        })
      } catch (e) {}
      this.getUnreadCount(true)
      this.getList(false)
    },
    page_to(targetUrl) {
      if (!targetUrl) return;
      this.$router.push({ path: targetUrl, params: {}, query: {} });
    },
    getList() {
      this.loading = true;
      getAggregatedUnreadNotifyList(60).then(response => {
        this.list = this.mergeWithLocalMission(response.data || []);
        this.getUnreadCount(false);
        this.loading = false;
      }).catch(() => {
        getUnreadNotifyMessageList().then(response => {
          this.list = this.mergeWithLocalMission(response.data || []);
          this.getUnreadCount(false);
          this.loading = false;
        }).catch(() => { this.loading = false });
      });
    },
    getUnreadCount(detectIncrease) {
      getAggregatedUnreadNotifyCount().then(response => {
        const localExtra = collectLocalMissionNotifications(this.userInfo, false).length
        const count = (Number(response.data) || 0) + localExtra
        if (detectIncrease && count > this.lastUnreadCount && this.lastUnreadCount >= 0) {
          getAggregatedUnreadNotifyList(60).then(res => {
            const list = this.mergeWithLocalMission(res.data || [])
            this.list = list
            if (this.soundEnabled && list.length) {
              playNotifySound(maxUrgency(list))
            }
          }).catch(() => {})
        }
        this.unreadCount = count
        this.lastUnreadCount = count
      }).catch(() => {
        getUnreadNotifyMessageCount().then(response => {
          const count = Number(response.data) || 0
          this.unreadCount = count
          this.lastUnreadCount = count
        }).catch(() => {})
      })
    },
    goMyList() {
      this.popoverVisible = false;
      this.$router.push({ name: 'MyNotifyMessage' });
    },
    handlerMsg(msg) {
      try {
        let flag = this.myHandleMsg(msg);
        if (flag) return;
      } catch (e) {}
    },
    initWebSocket() {
      if (this.$socketPublic && typeof this.$socketPublic.dispatch === 'function') {
        this.$socketPublic.dispatch('webSocketInit');
      }
    },
  }
}
</script>

<style>
/* 仅约束通知铃铛角标，避免全局 .el-badge 把「99」顶偏盖住头像 */
.notify-message-wrap {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 28px;
  padding-right: 12px;
  margin-right: 6px;
  overflow: visible;
  vertical-align: middle;
}
.notify-message-wrap .el-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  line-height: 1;
  overflow: visible;
}
.notify-message-wrap .el-badge__content.is-fixed {
  top: 0;
  right: 0;
  transform: translateY(-40%) translateX(40%);
  z-index: 2;
  height: 18px;
  line-height: 18px;
  padding: 0 5px;
  font-size: 11px;
  border: none;
  box-shadow: 0 0 0 1px rgba(15, 26, 38, 0.85);
}

/* 弹层挂到 body，需非 scoped；暗色主题下固定不透明底色，避免被其他模块未定义 CSS 变量盖成透明 */
.el-popover.notify-message-popper {
  background: #0f1a26 !important;
  background-color: #0f1a26 !important;
  border: 1px solid rgba(94, 200, 255, 0.28) !important;
  box-shadow: 0 12px 36px rgba(0, 0, 0, 0.68) !important;
  color: #e8eef8 !important;
  padding: 14px 16px !important;
  border-radius: 8px !important;
  z-index: 3000 !important;
}
.el-popover.notify-message-popper[x-placement^="bottom"] .popper__arrow {
  border-bottom-color: rgba(94, 200, 255, 0.28) !important;
}
.el-popover.notify-message-popper[x-placement^="bottom"] .popper__arrow::after {
  border-bottom-color: #0f1a26 !important;
}
.el-popover.notify-message-popper[x-placement^="top"] .popper__arrow {
  border-top-color: rgba(94, 200, 255, 0.28) !important;
}
.el-popover.notify-message-popper[x-placement^="top"] .popper__arrow::after {
  border-top-color: #0f1a26 !important;
}
.notify-message-popper .notify-panel {
  background-color: #0f1a26;
}
.notify-message-popper .notify-panel__head {
  padding-bottom: 8px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}
.notify-message-popper .notify-panel__title {
  color: #f5f8ff;
}
.notify-message-popper .notify-panel__tip {
  color: #b8c4d8;
  opacity: 1;
}
.notify-message-popper .notify-tabs .el-tabs__header {
  margin: 4px 0 10px;
  background: transparent;
}
.notify-message-popper .notify-tabs .el-tabs__nav-wrap::after {
  background-color: rgba(255, 255, 255, 0.1) !important;
}
.notify-message-popper .notify-tabs .el-tabs__item {
  color: #c5d0e2 !important;
}
.notify-message-popper .notify-tabs .el-tabs__item:hover {
  color: #eef3fb !important;
}
.notify-message-popper .notify-tabs .el-tabs__item.is-active {
  color: #5ec8ff !important;
  font-weight: 600;
}
.notify-message-popper .notify-tabs .el-tabs__active-bar {
  background-color: #5ec8ff !important;
}
.notify-message-popper .el-table {
  background-color: #132131 !important;
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 4px;
}
.notify-message-popper .el-table::before {
  background-color: rgba(255, 255, 255, 0.08) !important;
}
.notify-message-popper .el-table tr,
.notify-message-popper .el-table th,
.notify-message-popper .el-table td {
  background-color: #132131 !important;
  border-bottom-color: rgba(255, 255, 255, 0.08) !important;
}
.notify-message-popper .el-table th {
  background-color: #182a3f !important;
}
.notify-message-popper .el-table,
.notify-message-popper .el-table th,
.notify-message-popper .el-table td,
.notify-message-popper .el-table .cell {
  color: #e6edf7;
}
.notify-message-popper .el-table th > .cell {
  color: #d2dbeb;
  font-weight: 600;
}
.notify-message-popper .el-table--enable-row-hover .el-table__body tr:hover > td {
  background-color: #1c3149 !important;
  color: #ffffff;
}
.notify-message-popper .notify-clickable-row {
  cursor: pointer;
}
.notify-message-popper .notify-jump-btn {
  color: #5ec8ff !important;
  padding: 2px 4px !important;
}
.notify-message-popper .notify-jump-btn:hover {
  color: #ffffff !important;
}
.notify-message-popper .el-table__empty-block {
  background-color: #132131 !important;
}
.notify-message-popper .notify-panel__foot .el-button--text {
  color: #9ed4ff !important;
  background-color: transparent !important;
  border-color: rgba(94, 200, 255, 0.3) !important;
  padding: 5px 10px;
}
.notify-message-popper .notify-panel__foot .el-button--text:hover {
  color: #ffffff !important;
  background-color: rgba(94, 200, 255, 0.14) !important;
}
.notify-message-popper .el-table__empty-text {
  color: #aeb9cc;
}
</style>

<style scoped>
.notify-bell {
  font-size: 20px;
  cursor: pointer;
  vertical-align: middle;
  display: inline-block;
}
.notify-panel__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 4px;
}
.notify-panel__title {
  font-size: 15px;
  font-weight: 600;
  color: #f5f8ff;
}
.notify-panel__tip {
  font-size: 12px;
  color: #b8c4d8;
  opacity: 1;
}
.notify-panel__foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 10px;
}
.urgency-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  margin-right: 4px;
  vertical-align: middle;
}
.urgency-dot.urgent { background: #f56c6c; }
.urgency-dot.priority { background: #e6a23c; }
.urgency-dot.normal { background: #909399; }
.tab-badge {
  margin-left: 4px;
}
.tab-badge >>> .el-badge__content {
  position: static;
  transform: none;
}
</style>
