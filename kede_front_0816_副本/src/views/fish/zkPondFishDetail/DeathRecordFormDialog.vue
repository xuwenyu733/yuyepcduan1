<template>
  <el-dialog :title="title" :visible.sync="open" width="800px" v-dialogDrag append-to-body @closed="onClosed">
    <el-form ref="form" :model="form" :rules="rules" label-width="150px">
      <el-form-item label="存塘编号" prop="pondId">
        <el-select
          style="width:100%;"
          v-model="form.pondId"
          placeholder="请选择存塘编号"
          filterable
          clearable
          :disabled="editType === 2 || operationLoading"
          :loading="pondLoading"
          :no-data-text="pondLoading ? '数据正在加载中…' : '无数据'"
          @change="updatePondId"
        >
          <el-option
            v-for="(item, index) in pondList3"
            :key="item.id + '_pondId_' + index"
            :label="pondOptionLabel(item)"
            :value="item.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="批次编号" prop="batchNumber">
        <span v-if="pendingSource">来源待核实，按当前鱼池记录死亡量</span>
        <el-select v-else
          style="width:100%;"
          v-model="form.batchNumber"
          :disabled="editType === 2 || sourceLoading || !form.pondId || pondBatches.length === 1"
          placeholder="选择存塘后自动带出"
          filterable
          clearable
          @change="onBatchNumberChange"
        >
          <el-option
            v-for="(item, index) in pondBatches"
            :key="(item.id || item.relationOrderNo) + '_batch_' + index"
            :label="item.info || item.relationOrderNo"
            :value="item.relationOrderNo"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="鱼苗种类" prop="fishTypes">
        <span v-if="pendingSource">品种待核实</span>
        <el-select v-else
          v-model="form.productNo"
          :disabled="editType === 2 || sourceLoading || productBound || !form.batchNumber"
          placeholder="根据投放批次自动带出"
          filterable
          clearable
          size="small"
          style="width: 100%;"
          @change="updateProductId"
        >
          <el-option
            v-for="dict in availableProducts"
            :key="`${dict.productNo}_pro_${dict.id}`"
            :label="dict.info"
            :value="dict.productNo"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="死亡数量(尾)" prop="fishNum">
        <el-input v-model="form.fishNum" inputmode="numeric" placeholder="请输入死亡尾数" />
      </el-form-item>
      <el-form-item :label="textSpec ? '鱼苗规格' : '鱼苗规格(g/尾)'" prop="fishSpec">
        <el-input v-model="form.fishSpec" placeholder="选择存塘后按最近一次打样自动带出" disabled />
      </el-form-item>
      <el-form-item label="时间" prop="createTime">
        <el-date-picker
          clearable
          v-model="form.createTime"
          style="width: 100%;"
          type="datetime"
          value-format="timestamp"
          placeholder="选择时间"
          :picker-options="createTimePickerOptions"
        />
      </el-form-item>
      <el-form-item label="统计人" prop="userId">
        <el-select
          style="width:100%;"
          v-model="form.userId"
          placeholder="请选择统计人"
          filterable
          clearable
          @change="updateUserId"
        >
          <el-option
            v-for="(item, index) in userList1"
            :key="item.id + '_userId_' + index"
            :label="item.nickname"
            :value="item.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="原数据" prop="originData" v-if="editType == 2">
        <el-input v-model="form.originData" readonly placeholder="请输入原数据" />
      </el-form-item>
      <el-form-item label="差值" prop="differenceData" v-if="editType == 2">
        <el-input v-model="form.differenceData" readonly placeholder="请输入差值" />
      </el-form-item>
      <el-form-item label="变化比例" prop="changeRatio" v-if="editType == 2">
        <el-input v-model="form.changeRatio" readonly placeholder="请输入变化比例" />
      </el-form-item>
      <el-form-item label="原因" prop="reason" v-if="editType == 2">
        <el-input v-model="form.reason" placeholder="请输入原因" />
      </el-form-item>
    </el-form>
    <div slot="footer" class="dialog-footer">
      <el-button type="primary" @click="submitForm" :disabled="sourceLoading || pondLoading" :loading="operationLoading">确 定</el-button>
      <el-button @click="cancel">取 消</el-button>
    </div>
  </el-dialog>
</template>

<script>
import {
  createZkPondFishDetail,
  updateZkPondFishDetail,
  getZkPondFishDetail,
  getZkPondFishDetailPage
} from '@/api/fish/zkPondFishDetail'
import { getLastProofing } from '@/api/fish/zkFishProofing'
import { getUUID } from '@/utils'
import { loadDeptScopedPondList } from '@/utils/siteOptions'
import { buildSiteDisplayLabel } from '@/utils/siteDisplay'
import { notifyProductionRecordChanged } from '@/utils/productionRecordBridge'
import { KE_DE_ROLES, UserInfoKey } from '@/utils/constants'
import { listSimpleUsersByRole } from '@/api/system/user'
import { listForBatch } from '@/api/erp/purchaseIn'
import { getProductPage } from '@/api/erp/product'
import { getZkPondFishPage } from '@/api/fish/zkPondFish'
import { getZkSpecsLogPage } from '@/api/fish/zkSpecsLog'
import { splitBatchTokens } from '@/utils/batchTokens'

function validSpec(value) {
  const spec = String(value == null ? '' : value).trim()
  return /^(?:0+(?:\.0+)?(?:\s*g(?:\/尾)?)?|null|未知|-)$/i.test(spec) ? '' : spec
}

function isTextSpec(spec) {
  return !!validSpec(spec) && !/\d/.test(spec)
}

export default {
  name: 'DeathRecordFormDialog',
  data() {
    return {
      open: false,
      title: '',
      editType: 1,
      operationLoading: false,
      pondLoading: false,
      userInfo: {},
      pondList: [],
      pondList3: [],
      userList1: [],
      productList: [],
      purchaseBatches: [],
      pondBatches: [],
      stockRows: [],
      sourceRequest: 0,
      sourceLoading: false,
      productBound: false,
      sampledSpec: null,
      specsByPondId: {},
      pendingSource: false,
      form: {},
      rules: {
        fishNum: [{
          validator: (rule, value, callback) => {
            const error = this.quantityError(value)
            callback(error ? new Error(error) : undefined)
          },
          trigger: ['change', 'blur']
        }],
        createTime: [
          { required: true, message: '时间不能为空', trigger: 'change' },
          {
            validator: (rule, value, callback) => {
              if (value == null || value === '') return callback()
              const ts = Number(value)
              if (!Number.isFinite(ts)) return callback(new Error('请选择有效时间'))
              const endToday = new Date()
              endToday.setHours(23, 59, 59, 999)
              if (ts > endToday.getTime()) {
                callback(new Error('不能录入未来日期，避免存塘对账混乱'))
              } else {
                callback()
              }
            },
            trigger: ['change', 'blur']
          }
        ],
        batchNumber: [{
          validator: (rule, value, callback) => {
            if (this.pendingSource) return callback()
            if (value === null || value === undefined || String(value).trim() === '') {
              callback(new Error('未找到有效投放批次，请核对存塘记录'))
            } else if (!this.pondBatches.some(item => item.relationOrderNo === value)) {
              callback(new Error('请选择当前存塘的投放批次'))
            } else {
              callback()
            }
          },
          trigger: ['change', 'blur']
        }],
        pondId: [{ required: true, message: '存塘不能为空', trigger: 'change' }]
      },
      /** 禁止选未来日期（录入未来日期会打乱盘点/死亡链） */
      createTimePickerOptions: {
        disabledDate(time) {
          const end = new Date()
          end.setHours(23, 59, 59, 999)
          return time.getTime() > end.getTime()
        }
      },
      optionsPromise: null
    }
  },
  computed: {
    textSpec() {
      return isTextSpec(this.form.fishSpec)
    },
    availableProducts() {
      // 已投完的采购可能不在可用商品列表中，保留原始投放名称。
      const { productNo, fishName } = this.form
      if (!productNo || this.productList.some(p => p.productNo === productNo)) return this.productList
      return [{ productNo, info: fishName || productNo }, ...this.productList]
    }
  },
  watch: {
    'form.fishNum'() {
      this.calculateQuantity()
    }
  },
  created() {
    try {
      this.userInfo = JSON.parse(localStorage.getItem(UserInfoKey) || '{}') || {}
    } catch (e) {
      this.userInfo = {}
    }
  },
  methods: {
    /** 与死亡量存活率筛选一致：车间-系统-池名 */
    pondOptionLabel(item) {
      if (!item) return ''
      return buildSiteDisplayLabel(item) || item.pondName || item.pondDetailNum || ''
    },
    quantityError(value) {
      if (value == null || !String(value).trim()) return '死亡数量不能为空'
      if (!/^[1-9]\d*$/.test(String(value).trim()) || !Number.isSafeInteger(Number(value))) {
        return '死亡数量必须是正整数'
      }
      const { pondId, inventoryFishNum, historyFishNum, originData } = this.form
      if (!pondId) return '请先选择存塘'
      const before = inventoryFishNum != null ? inventoryFishNum : historyFishNum
      const pond = this.pondList.find(p => String(p.id) === String(pondId))
      const limits = []
      if (before != null) limits.push(Number(before))
      if (pond && pond.fishNum != null) {
        limits.push(Number(pond.fishNum) + (this.editType === 2 ? Number(originData) : 0))
      }
      if (limits.length && Number(value) > Math.min(...limits)) return '死亡数量不能超过可用存鱼量'
      return ''
    },
    calculateQuantity() {
      const form = this.form
      const before = form.inventoryFishNum != null ? form.inventoryFishNum : form.historyFishNum
      const valid = !this.quantityError(form.fishNum)
      form.currFishNum = valid && before != null ? Number(before) - Number(form.fishNum) : null
      if (this.editType === 2) {
        form.differenceData = valid ? Number(form.fishNum) - Number(form.originData) : null
        form.changeRatio = valid && Number(form.originData) > 0
          ? (form.differenceData / Number(form.originData)).toFixed(2) : null
      }
    },
    ensureOptions(forcePond) {
      this.optionsPromise = Promise.all([
        this.getPondList(!!forcePond),
        this.getUserList(),
        this.getBatchNumerList(),
        this.getProductList(),
        this.loadCurrentSpecs()
      ])
      return this.optionsPromise
    },
    /** 对外：打开新增（每次强制拉取最新存塘鱼数，确保修正/投喂后鱼数实时一致） */
    openAdd() {
      this.editType = 1
      this.reset()
      this.open = true
      this.title = '添加死亡记录'
      const form = this.form
      this.ensureOptions(true).then(() => {
        if (form !== this.form || form.pondId) return
        try {
          const uid = (this.userInfo && this.userInfo.userId) ||
            (this.$store && this.$store.getters && this.$store.getters.userId)
          if (uid != null && uid !== '') this.updateUserId(parseInt(uid, 10))
        } catch (e) { /* ignore */ }
      })
      try {
        const uuid = typeof getUUID === 'function' ? getUUID() : String(Date.now())
        this.form.fid = String(uuid).replace(/-/g, '')
      } catch (e) {
        this.form.fid = String(Date.now())
      }
    },
    /** 对外：打开修正 */
    openEdit(row) {
      if (!row || row.id == null) return
      this.editType = 2
      this.reset()
      const original = this.form
      Promise.all([getZkPondFishDetail(row.id), this.ensureOptions(true)]).then(([response]) => {
        if (this.form !== original || !response.data) return
        this.form = { ...original, ...response.data, originData: response.data.fishNum }
        this.pendingSource = this.isPendingStock(this.form)
        this.pondBatches = this.batchOptions(this.form.batchNumber)
        this.calculateQuantity()
        this.open = true
        this.title = '修正死亡记录'
        if (!this.form.fid) {
          this.form.fid = String(getUUID()).replace(/-/g, '')
        }
      })
    },
    cancel() {
      this.open = false
      this.reset()
    },
    onClosed() {
      this.reset()
    },
    reset() {
      ++this.sourceRequest
      this.sourceLoading = false
      this.pendingSource = false
      this.pondBatches = []
      this.stockRows = []
      this.productBound = false
      this.sampledSpec = null
      this.form = {
        id: undefined,
        zkPondFishId: undefined,
        workshopId: undefined,
        pondName: undefined,
        pondId: undefined,
        batchNumber: undefined,
        productNo: undefined,
        fishTypes: undefined,
        fishName: undefined,
        fishNum: undefined,
        addType: '-2',
        userId: undefined,
        deptId: undefined,
        fid: undefined,
        createTime: new Date().getTime(),
        pondScale: undefined,
        historyFishNum: undefined,
        inventoryFishNum: undefined,
        currFishNum: undefined,
        fishSpec: '',
        supplier: undefined,
        supplierAddress: undefined,
        supplierId: undefined,
        pondDetailNum: undefined,
        pondSystemName: undefined,
        pondNum: undefined,
        workshopName: undefined,
        userName: undefined,
        originData: undefined,
        differenceData: undefined,
        changeRatio: undefined,
        reason: undefined
      }
      this.$nextTick(() => {
        if (this.$refs.form && this.$refs.form.clearValidate) this.$refs.form.clearValidate()
      })
    },
    batchOptions(raw) {
      const keys = splitBatchTokens(raw)
      if (keys.length > 1) keys.unshift(keys.join(','))
      return keys.map(no => this.purchaseBatches.find(b => b.relationOrderNo === no) ||
        { relationOrderNo: no, info: no.includes(',') ? '混批 ' + no : no })
    },
    onBatchNumberChange(value) {
      const selected = splitBatchTokens(value)
      const batch = selected.join(',')
      this.clearSource()
      this.productBound = false
      if (!batch || !this.pondBatches.some(b => b.relationOrderNo === batch)) return
      this.form.batchNumber = batch
      const inputs = selected.map(no => {
        const stock = this.stockRows.find(d => d.batchNumber === no) || {}
        const purchase = this.purchaseBatches.find(b => b.relationOrderNo === no) || {}
        const productNo = stock.productNo && stock.productNo !== '0' ? stock.productNo : purchase.productNo
        return { stock, purchase, productNo }
      })
      // 多批同一商品的鱼池可按池登记。商品不同时不擅自取第一批。
      const { stock, purchase, productNo } = inputs[0]
      if (inputs.every(input => input.productNo === productNo)) {
        const product = this.productList.find(p => p.productNo === productNo) || {}
        this.form.productNo = productNo
        this.productBound = !!productNo
        this.form.fishName = product.productName || product.name || purchase.productName || stock.fishName
        this.form.fishTypes = stock.fishTypes || product.fishTypes || purchase.fishTypes
        if (inputs.length === 1 || inputs.every(i => i.stock.supplierId === stock.supplierId && i.purchase.supplierId === purchase.supplierId)) {
          this.form.supplier = stock.supplier || purchase.supplierName
          this.form.supplierAddress = stock.supplierAddress || purchase.supplierAddress
          this.form.supplierId = stock.supplierId || purchase.supplierId
        }
        const spec = validSpec(stock.fishSpec) || validSpec(purchase.productSpec) ||
          validSpec(purchase.standard) || validSpec(product.standard)
        this.form.fishSpec = isTextSpec(spec) ? spec : (this.sampledSpec || spec)
      }
      this.$nextTick(() => {
        if (this.$refs.form) this.$refs.form.clearValidate('batchNumber')
      })
    },
    getBatchNumerList() {
      return listForBatch({
        pageNo: 1,
        pageSize: 500,
        orderNo: null,
        outKind: '1',
        productName: null,
        userId: null,
        categoryId: '7',
        createTime: [],
        oType: 1
      }).then(response => {
        let list = response.data || []
        if (!Array.isArray(list)) list = []
        list.forEach(item => {
          item.info = [item.relationOrderNo, item.productName, item.supplierName].filter(Boolean).join(' · ')
        })
        this.purchaseBatches = list
      }).catch(() => {
        this.purchaseBatches = []
      })
    },
    updateProductId(currId) {
      const item = this.productList.find(obj => obj.productNo === currId)
      this.form.fishName = item ? item.productName || item.name : null
      this.form.fishTypes = item ? item.fishTypes : null
      const spec = item && validSpec(item.standard)
      this.form.fishSpec = isTextSpec(spec) ? spec : (this.sampledSpec || spec || '')
    },
    getProductList() {
      this.productList = []
      return getProductPage({ pageNo: 1, pageSize: 500, categoryId: 7 }).then(response => {
        const list = (response.data && response.data.list) || []
        this.productList.push(...list)
        this.productList.forEach(obj => {
          obj.info = [obj.productName || obj.name, obj.productBrand].filter(Boolean).join(' · ')
        })
      }).catch(() => {})
    },
    updateUserId(userId) {
      const item = (this.userList1 || []).find(obj => obj.id == userId)
      if (!item) return
      this.form.userId = item.id
      this.form.deptId = item.deptId
      this.form.userName = item.nickname
    },
    getUserList() {
      this.userList1 = []
      return listSimpleUsersByRole(KE_DE_ROLES).then(response => {
        const seen = new Set()
        ;(response.data || []).forEach(obj => {
          if (!obj || obj.id == null || seen.has(String(obj.id))) return
          seen.add(String(obj.id))
          this.userList1.push({
            ...obj,
            nickname: obj.deptName ? `${obj.deptName}-${obj.nickname}` : obj.nickname
          })
        })
      }).catch(() => {})
    },
    loadCurrentSpecs() {
      return getZkSpecsLogPage({ pageNo: 1, pageSize: 500 }).then(res => {
        const byPondId = {}
        const list = ((res.data && res.data.list) || []).slice()
          .sort((a, b) => Number(b.createTime || 0) - Number(a.createTime || 0))
        list.forEach(item => {
          const spec = Number(item.acturalSpecs) > 0 ? item.acturalSpecs : item.predictSpecs
          if (!(Number(spec) > 0)) return
          if (item.pondId != null && byPondId[String(item.pondId)] == null) byPondId[String(item.pondId)] = spec
        })
        this.specsByPondId = byPondId
      }).catch(() => {})
    },
    isPendingStock(row) {
      return !!row && !row.batchNumber && !row.fishTypes && String(row.remark || '').includes('来源待核实')
    },
    async fillBatchFromPond(item, requestId) {
      const form = this.form
      this.sourceLoading = true
      try {
        // 即使主档有批号也读取同池投放，避免已用完的采购在下拉中消失或文字规格被 0 覆盖。
        const [fishResult, stockResult, sample] = await Promise.all([
          getZkPondFishPage({ pageNo: 1, pageSize: 20, pondId: item.id }).catch(() => null),
          getZkPondFishDetailPage({ pageNo: 1, pageSize: 100, pondId: item.id, addType: '1' }).catch(() => null),
          getLastProofing(item.id).catch(() => null),
          this.optionsPromise
        ])
        if (requestId !== this.sourceRequest || this.form !== form) return
        const samePond = row => String(row.pondId) === String(item.id)
        const fish = (((fishResult || {}).data || {}).list || []).find(samePond)
        this.stockRows = (((stockResult || {}).data || {}).list || []).filter(samePond)
        const stock = this.stockRows[0]
        form.zkPondFishId = fish ? fish.id : (stock && stock.zkPondFishId)
        const batch = item.batchNumber || (fish && fish.batchNumber) || (stock && stock.batchNumber)
        if (!batch && this.isPendingStock(stock)) {
          this.pendingSource = true
          form.fishSpec = stock.fishSpec
          form.fishName = stock.fishName
          this.$nextTick(() => this.$refs.form && this.$refs.form.clearValidate('batchNumber'))
          return
        }
        const measured = sample && sample.data && sample.data.avgSpecs
        this.sampledSpec = Number(measured) > 0 ? measured : this.specsByPondId[String(item.id)]
        this.pondBatches = this.batchOptions(batch)
        if (this.pondBatches.length) this.onBatchNumberChange(this.pondBatches[0].relationOrderNo)
      } finally {
        if (requestId === this.sourceRequest) this.sourceLoading = false
      }
    },
    clearSource() {
      for (const key of ['batchNumber', 'productNo', 'fishTypes', 'fishName', 'fishSpec',
        'supplier', 'supplierAddress', 'supplierId']) this.$set(this.form, key, null)
    },
    updatePondId(currId) {
      const requestId = ++this.sourceRequest
      this.clearSource()
      this.pendingSource = false
      this.sourceLoading = false
      this.productBound = false
      this.pondBatches = []
      this.stockRows = []
      this.sampledSpec = null
      this.form.zkPondFishId = null
      this.form.fishNum = undefined
      this.form.historyFishNum = null
      this.form.inventoryFishNum = null
      this.$nextTick(() => this.$refs.form && this.$refs.form.clearValidate(['fishNum', 'batchNumber']))
      const pools = (this.pondList3 && this.pondList3.length) ? this.pondList3 : this.pondList
      const item = (pools || []).find(obj => obj.id == currId)
      if (!item) return
      this.form.workshopName = item.workshopName
      this.form.workshopId = item.workshopId
      this.form.pondName = item.pondName
      this.form.pondNum = item.pondNum
      this.form.pondScale = item.pondScale
      this.form.historyFishNum = item.fishNum
      this.form.inventoryFishNum = item.fishNum
      this.form.pondId = item.id
      this.form.userName = item.userName
      this.form.userId = item.userId
      this.form.pondDetailNum = item.pondDetailNum
      this.form.pondSystemName = item.pondSystemName
      this.form.deptId = item.deptId
      return this.fillBatchFromPond(item, requestId)
    },
    getPondList(force) {
      if (!force && this.pondList3 && this.pondList3.length) {
        return Promise.resolve(this.pondList3)
      }
      if (!(this.pondList3 && this.pondList3.length)) this.pondLoading = true
      return loadDeptScopedPondList({ force: !!force }).then(list => {
        const rows = Array.isArray(list) ? list.slice() : []
        this.pondList = rows
        this.pondList3 = rows.slice().sort((a, b) => (Number(b.fishNum) || 0) - (Number(a.fishNum) || 0))
        return this.pondList3
      }).catch(() => {
        if (!(this.pondList3 && this.pondList3.length)) {
          this.pondList = []
          this.pondList3 = []
        }
        return this.pondList3 || []
      }).finally(() => {
        this.pondLoading = false
      })
    },
    submitForm() {
      if (this.operationLoading || this.sourceLoading || this.pondLoading) return
      this.calculateQuantity()
      const form = this.form
      this.$refs.form.validate(async valid => {
        if (!valid || form !== this.form || this.operationLoading) return
        const editing = form.id != null
        if (editing && form.differenceData && !String(form.reason || '').trim()) {
          this.$modal.msgWarning('修正原因不能为空')
          return
        }
        this.operationLoading = true
        try {
          const payload = { ...form, fishNum: Number(form.fishNum) }
          if (editing) await updateZkPondFishDetail(payload)
          else await createZkPondFishDetail(payload)
          this.$modal.msgSuccess(editing ? '修正成功' : '新增成功')
          if (this.form === form) this.open = false
          notifyProductionRecordChanged({ type: 'death', pondId: payload.pondId, source: 'dead-dialog' })
          this.$emit('success', { mode: editing ? 'update' : 'create', form: payload })
        } catch (e) {
          this.$modal.msgError((e && e.message) || '保存失败，请检查必填项与权限')
        } finally {
          this.operationLoading = false
        }
      })
    }
  }
}
</script>
