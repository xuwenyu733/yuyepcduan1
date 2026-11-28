<template>
  <div class="app-container">
    <!-- 搜索工作栏 -->
    <el-form :model="queryParams" ref="queryForm" size="small" :inline="true" v-show="showSearch" label-width="80px">
      <el-form-item label="申请人" prop="applicantName">
        <el-input
          v-model="queryParams.applicantName"
          placeholder="请输入申请人姓名"
          clearable
          @keyup.enter.native="handleQuery"
        />
      </el-form-item>
      <el-form-item label="离职类型" prop="leaveType">
        <el-select v-model="queryParams.leaveType" placeholder="请选择离职类型" clearable>
          <el-option v-for="item in leaveTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="审批状态" prop="status">
        <el-select v-model="queryParams.status" placeholder="请选择审批状态" clearable>
          <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="申请日期" prop="dateRange">
        <el-date-picker
          v-model="queryParams.dateRange"
          style="width: 240px"
          value-format="yyyy-MM-dd"
          type="daterange"
          range-separator="-"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
        />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="el-icon-search" @click="handleQuery">搜索</el-button>
        <el-button icon="el-icon-refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <!-- 操作工具栏 -->
    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button type="primary" plain icon="el-icon-plus" size="mini" @click="handleAdd">新增离职申请</el-button>
      </el-col>
      <el-col :span="1.5">
        <el-button type="warning" plain icon="el-icon-download" size="mini" @click="handleExport">导出</el-button>
      </el-col>
      <right-toolbar :showSearch.sync="showSearch" @queryTable="getList" />
    </el-row>

    <!-- 列表 -->
    <el-table v-loading="loading" :data="pagedList">
      <el-table-column label="申请编号" align="center" prop="applyNo" width="160" />
      <el-table-column label="申请人" align="center" prop="applicantName" width="120" />
      <el-table-column label="所属部门" align="center" prop="deptName" min-width="130" show-overflow-tooltip />
      <el-table-column label="岗位" align="center" prop="postName" width="120" show-overflow-tooltip />
      <el-table-column label="离职类型" align="center" prop="leaveType" width="110">
        <template v-slot="scope">
          <span>{{ getLeaveTypeLabel(scope.row.leaveType) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="预计离职日期" align="center" prop="expectedLeaveDate" width="130" />
      <el-table-column label="离职原因" align="center" prop="reason" min-width="180" show-overflow-tooltip />
      <el-table-column label="审批状态" align="center" prop="status" width="100">
        <template v-slot="scope">
          <el-tag :type="getStatusTagType(scope.row.status)" size="small">
            {{ getStatusLabel(scope.row.status) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="申请时间" align="center" prop="createTime" width="170" />
      <el-table-column label="操作" align="center" width="220" class-name="small-padding fixed-width">
        <template v-slot="scope">
          <el-button size="mini" type="text" icon="el-icon-view" @click="handleDetail(scope.row)">详情</el-button>
          <el-button
            v-if="scope.row.status === 0"
            size="mini"
            type="text"
            icon="el-icon-edit"
            @click="handleUpdate(scope.row)"
          >修改</el-button>
          <el-button
            v-if="scope.row.status === 0"
            size="mini"
            type="text"
            icon="el-icon-check"
            @click="handleApprove(scope.row, 1)"
          >通过</el-button>
          <el-button
            v-if="scope.row.status === 0"
            size="mini"
            type="text"
            icon="el-icon-close"
            @click="handleApprove(scope.row, 2)"
          >驳回</el-button>
          <el-button size="mini" type="text" icon="el-icon-delete" @click="handleDelete(scope.row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <pagination
      v-show="total > 0"
      :total="total"
      :page.sync="queryParams.pageNo"
      :limit.sync="queryParams.pageSize"
      @pagination="getList"
    />

    <!-- 新增 / 修改对话框 -->
    <el-dialog :title="title" :visible.sync="open" width="680px" append-to-body>
      <el-form ref="form" :model="form" :rules="rules" label-width="110px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="申请人" prop="applicantName">
              <el-input v-model="form.applicantName" placeholder="请输入申请人姓名" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="所属部门" prop="deptName">
              <el-input v-model="form.deptName" placeholder="请输入所属部门" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="岗位" prop="postName">
              <el-input v-model="form.postName" placeholder="请输入当前岗位" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="离职类型" prop="leaveType">
              <el-select v-model="form.leaveType" placeholder="请选择离职类型" style="width: 100%">
                <el-option v-for="item in leaveTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="入职日期" prop="entryDate">
              <el-date-picker
                v-model="form.entryDate"
                type="date"
                value-format="yyyy-MM-dd"
                placeholder="选择入职日期"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="预计离职日期" prop="expectedLeaveDate">
              <el-date-picker
                v-model="form.expectedLeaveDate"
                type="date"
                value-format="yyyy-MM-dd"
                placeholder="选择预计离职日期"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="离职原因" prop="reason">
          <el-input v-model="form.reason" type="textarea" :rows="3" placeholder="请输入离职原因" />
        </el-form-item>
        <el-form-item label="工作交接说明" prop="handoverNote">
          <el-input v-model="form.handoverNote" type="textarea" :rows="3" placeholder="请输入工作交接人及交接事项" />
        </el-form-item>
      </el-form>
      <div slot="footer" class="dialog-footer">
        <el-button type="primary" @click="submitForm">确 定</el-button>
        <el-button @click="cancel">取 消</el-button>
      </div>
    </el-dialog>

    <!-- 详情对话框 -->
    <el-dialog title="离职申请详情" :visible.sync="detailOpen" width="640px" append-to-body>
      <el-descriptions :column="2" border size="small" v-if="detailRow">
        <el-descriptions-item label="申请编号">{{ detailRow.applyNo }}</el-descriptions-item>
        <el-descriptions-item label="审批状态">
          <el-tag :type="getStatusTagType(detailRow.status)" size="mini">
            {{ getStatusLabel(detailRow.status) }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="申请人">{{ detailRow.applicantName }}</el-descriptions-item>
        <el-descriptions-item label="所属部门">{{ detailRow.deptName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="岗位">{{ detailRow.postName || '-' }}</el-descriptions-item>
        <el-descriptions-item label="离职类型">{{ getLeaveTypeLabel(detailRow.leaveType) }}</el-descriptions-item>
        <el-descriptions-item label="入职日期">{{ detailRow.entryDate || '-' }}</el-descriptions-item>
        <el-descriptions-item label="预计离职日期">{{ detailRow.expectedLeaveDate || '-' }}</el-descriptions-item>
        <el-descriptions-item label="申请时间" :span="2">{{ detailRow.createTime }}</el-descriptions-item>
        <el-descriptions-item label="离职原因" :span="2">{{ detailRow.reason || '-' }}</el-descriptions-item>
        <el-descriptions-item label="工作交接说明" :span="2">{{ detailRow.handoverNote || '-' }}</el-descriptions-item>
        <el-descriptions-item v-if="detailRow.approveRemark" label="审批意见" :span="2">{{ detailRow.approveRemark }}</el-descriptions-item>
      </el-descriptions>
      <div slot="footer" class="dialog-footer">
        <el-button @click="detailOpen = false">关 闭</el-button>
      </div>
    </el-dialog>
  </div>
</template>

<script>
import { UserInfoKey } from '@/utils/constants'
import { getTenantId } from '@/utils/auth'

const LEAVE_TYPE_OPTIONS = [
  { value: 'personal', label: '个人原因辞职' },
  { value: 'contract_end', label: '合同到期不续签' },
  { value: 'probation', label: '试用期离职' },
  { value: 'other', label: '其他原因' }
]

const STATUS_OPTIONS = [
  { value: 0, label: '待审批', tag: 'warning' },
  { value: 1, label: '已通过', tag: 'success' },
  { value: 2, label: '已驳回', tag: 'danger' }
]

function formatNow() {
  const d = new Date()
  const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

export default {
  name: 'LeaveApply',
  data() {
    return {
      loading: false,
      showSearch: true,
      allList: [],
      filteredList: [],
      total: 0,
      open: false,
      detailOpen: false,
      detailRow: null,
      title: '',
      leaveTypeOptions: LEAVE_TYPE_OPTIONS,
      statusOptions: STATUS_OPTIONS,
      queryParams: {
        pageNo: 1,
        pageSize: 10,
        applicantName: '',
        leaveType: '',
        status: null,
        dateRange: []
      },
      form: {},
      rules: {
        applicantName: [{ required: true, message: '申请人不能为空', trigger: 'blur' }],
        leaveType: [{ required: true, message: '请选择离职类型', trigger: 'change' }],
        expectedLeaveDate: [{ required: true, message: '请选择预计离职日期', trigger: 'change' }],
        reason: [{ required: true, message: '请输入离职原因', trigger: 'blur' }]
      }
    }
  },
  computed: {
    pagedList() {
      const start = (this.queryParams.pageNo - 1) * this.queryParams.pageSize
      return this.filteredList.slice(start, start + this.queryParams.pageSize)
    }
  },
  created() {
    this.loadStorage()
    this.getList()
  },
  methods: {
    storageKey() {
      const tenantId = getTenantId() || '1'
      return `kede:hr:leaveApply:v1:t${tenantId}`
    },
    currentUserInfo() {
      try {
        return JSON.parse(localStorage.getItem(UserInfoKey) || '{}') || {}
      } catch (e) {
        return {}
      }
    },
    loadStorage() {
      try {
        const raw = localStorage.getItem(this.storageKey())
        const parsed = raw ? JSON.parse(raw) : []
        this.allList = Array.isArray(parsed) ? parsed : []
      } catch (e) {
        this.allList = []
      }
    },
    saveStorage() {
      try {
        localStorage.setItem(this.storageKey(), JSON.stringify(this.allList))
      } catch (e) {
        console.warn('[LeaveApply] save storage failed', e)
      }
    },
    getLeaveTypeLabel(val) {
      const hit = this.leaveTypeOptions.find(item => item.value === val)
      return hit ? hit.label : (val || '-')
    },
    getStatusLabel(val) {
      const hit = this.statusOptions.find(item => item.value === Number(val))
      return hit ? hit.label : '待审批'
    },
    getStatusTagType(val) {
      const hit = this.statusOptions.find(item => item.value === Number(val))
      return hit ? hit.tag : 'info'
    },
    getList() {
      this.loading = true
      const { applicantName, leaveType, status, dateRange } = this.queryParams
      const nameKw = String(applicantName || '').trim().toLowerCase()
      const startDate = Array.isArray(dateRange) && dateRange[0] ? dateRange[0] : ''
      const endDate = Array.isArray(dateRange) && dateRange[1] ? dateRange[1] : ''
      this.filteredList = this.allList.filter(row => {
        if (nameKw && !String(row.applicantName || '').toLowerCase().includes(nameKw)) return false
        if (leaveType && row.leaveType !== leaveType) return false
        if (status !== null && status !== '' && status !== undefined && Number(row.status) !== Number(status)) return false
        if (startDate || endDate) {
          const day = String(row.createTime || '').slice(0, 10)
          if (startDate && day < startDate) return false
          if (endDate && day > endDate) return false
        }
        return true
      })
      this.total = this.filteredList.length
      this.loading = false
    },
    handleQuery() {
      this.queryParams.pageNo = 1
      this.getList()
    },
    resetQuery() {
      this.resetForm('queryForm')
      this.queryParams.applicantName = ''
      this.queryParams.leaveType = ''
      this.queryParams.status = null
      this.queryParams.dateRange = []
      this.handleQuery()
    },
    reset() {
      const user = this.currentUserInfo()
      this.form = {
        id: null,
        applyNo: '',
        applicantName: user.nickname || user.username || (this.$store.getters && this.$store.getters.nickname) || '',
        deptName: (user.deptDO && user.deptDO.name) || user.deptName || '',
        postName: '',
        leaveType: 'personal',
        entryDate: '',
        expectedLeaveDate: '',
        reason: '',
        handoverNote: '',
        status: 0,
        approveRemark: '',
        createTime: ''
      }
      this.resetForm('form')
    },
    handleAdd() {
      this.reset()
      this.title = '新增离职申请'
      this.open = true
    },
    handleUpdate(row) {
      this.reset()
      this.form = Object.assign({}, row)
      this.title = '修改离职申请'
      this.open = true
    },
    handleDetail(row) {
      this.detailRow = Object.assign({}, row)
      this.detailOpen = true
    },
    cancel() {
      this.open = false
      this.reset()
    },
    submitForm() {
      this.$refs.form.validate(valid => {
        if (!valid) return
        if (this.form.id != null) {
          const idx = this.allList.findIndex(item => item.id === this.form.id)
          if (idx >= 0) {
            this.$set(this.allList, idx, Object.assign({}, this.allList[idx], this.form))
          }
          this.saveStorage()
          this.$modal.msgSuccess('修改成功')
          this.open = false
          this.getList()
          return
        }
        const now = Date.now()
        const record = Object.assign({}, this.form, {
          id: now,
          applyNo: `LZ${String(now).slice(-8)}`,
          status: 0,
          createTime: formatNow()
        })
        this.allList.unshift(record)
        this.saveStorage()
        this.$modal.msgSuccess('提交成功')
        this.open = false
        this.getList()
      })
    },
    handleApprove(row, nextStatus) {
      const actionLabel = nextStatus === 1 ? '通过' : '驳回'
      this.$prompt(`请输入${actionLabel}意见（可选）`, `${actionLabel}离职申请`, {
        confirmButtonText: '确定',
        cancelButtonText: '取消',
        inputPlaceholder: `确认${actionLabel}该离职申请`
      }).then(({ value }) => {
        const idx = this.allList.findIndex(item => item.id === row.id)
        if (idx >= 0) {
          this.$set(this.allList, idx, Object.assign({}, this.allList[idx], {
            status: nextStatus,
            approveRemark: value || `已${actionLabel}`
          }))
          this.saveStorage()
          this.getList()
          this.$modal.msgSuccess(`已${actionLabel}`)
        }
      }).catch(() => {})
    },
    handleDelete(row) {
      this.$modal.confirm(`是否确认删除离职申请「${row.applyNo}」？`).then(() => {
        this.allList = this.allList.filter(item => item.id !== row.id)
        this.saveStorage()
        this.getList()
        this.$modal.msgSuccess('删除成功')
      }).catch(() => {})
    },
    handleExport() {
      if (!this.filteredList.length) {
        this.$modal.msgWarning('当前没有可导出的数据')
        return
      }
      const headers = ['申请编号', '申请人', '所属部门', '岗位', '离职类型', '入职日期', '预计离职日期', '离职原因', '审批状态', '申请时间']
      const rows = this.filteredList.map(r => [
        r.applyNo,
        r.applicantName,
        r.deptName,
        r.postName,
        this.getLeaveTypeLabel(r.leaveType),
        r.entryDate,
        r.expectedLeaveDate,
        r.reason,
        this.getStatusLabel(r.status),
        r.createTime
      ].map(v => `"${String(v == null ? '' : v).replace(/"/g, '""')}"`).join(','))
      const csv = '\uFEFF' + [headers.join(','), ...rows].join('\n')
      const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' })
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = '离职申请列表.csv'
      document.body.appendChild(a)
      a.click()
      document.body.removeChild(a)
      URL.revokeObjectURL(url)
    }
  }
}
</script>
