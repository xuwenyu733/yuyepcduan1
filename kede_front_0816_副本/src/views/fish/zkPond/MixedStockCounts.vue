<template>
  <el-form-item v-if="items.length > 1" :label="label">
    <div v-for="(item, index) in items" :key="index" class="species-count">
      <label :for="'species-' + _uid + '-' + index">
        {{ item.fishName || getDictDataLabel(DICT_TYPE.ZK_POND_FISH_TYPES, item.fishType) || item.productNo || item.fishType }}<span v-if="item.fishSpec">（{{ item.fishSpec }} g/尾）</span>
        <small>原记 {{ item.fishNum == null ? '未知' : item.fishNum }} 尾</small>
      </label>
      <el-input :id="'species-' + _uid + '-' + index" :value="readings[index]"
                inputmode="numeric" size="small" placeholder="实际尾数" @input="$set(readings, index, $event)">
        <template slot="append">尾</template>
      </el-input>
    </div>
    <span>目标合计 {{ total }} 尾，已填写 {{ sum }} 尾</span>
  </el-form-item>
</template>

<script>
export default {
  name: 'MixedStockCounts',
  props: {
    items: { type: Array, required: true },
    total: { type: Number, required: true },
    label: { type: String, default: '各鱼种实数' }
  },
  data() {
    return { readings: [] }
  },
  computed: {
    sum() {
      return this.readings.reduce((sum, value) => sum + (Number(value) || 0), 0)
    }
  },
  methods: {
    confirmedCounts() {
      if (!this.items.every((item, i) => /^\d+$/.test(this.readings[i]) && Number.isSafeInteger(Number(this.readings[i])))) {
        this.$modal.msgWarning('请逐个填写各鱼种的实际尾数，没有的填 0')
        return null
      }
      if (this.sum !== this.total) {
        this.$modal.msgWarning('各鱼种尾数之和须等于修正后的总尾数')
        return null
      }
      return this.items.map((item, i) => Object.assign({}, item, { fishNum: Number(this.readings[i]) }))
    }
  }
}
</script>

<style scoped>
.species-count { display: flex; align-items: center; gap: 12px; margin-bottom: 4px; }
.species-count label { flex: 1; line-height: 1.4; }
.species-count small { display: block; }
.species-count .el-input { width: 132px; }
</style>
