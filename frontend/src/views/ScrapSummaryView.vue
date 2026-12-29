<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { qmsApi } from '@/api/qms'
import type { Nonconformity } from '@/types/qms'
import { factoryNo, materialNo } from './nonconformityDetailDisplay'
import { buildScrapSummaryRows, scrapSummaryKey, withScrapRates } from './scrapSummary'

const loading = ref(false)
const nonconformities = ref<Nonconformity[]>([])
const rows = computed(() => nonconformities.value.flatMap((ncr) =>
  ncr.details.map((detail) => ({ ncr, detail }))))
const filters = reactive({ ncrNo: '', dateRange: [] as string[], process: '', department: '',
  workOrderNo: '', customerOrderNo: '', internalNo: '', materialNo: '' })
const appliedFilters = ref({ ...filters, dateRange: [] as string[] })
const filteredRows = computed(() => rows.value.filter(({ ncr, detail }) => {
  const filter = appliedFilters.value
  return (!filter.ncrNo || ncr.ncrNo.toLowerCase().includes(filter.ncrNo.toLowerCase()))
    && (!filter.dateRange.length || Boolean(ncr.detectionDate && ncr.detectionDate >= filter.dateRange[0] && ncr.detectionDate <= filter.dateRange[1]))
    && (!filter.process || (ncr.processName ?? '').includes(filter.process) || (detail.processName ?? '').includes(filter.process))
    && (!filter.department || (ncr.responsibleDepartment ?? '').includes(filter.department))
    && (!filter.workOrderNo || (detail.workOrderNo ?? '').includes(filter.workOrderNo))
    && (!filter.customerOrderNo || (detail.customerOrderNo ?? '').toLowerCase().includes(filter.customerOrderNo.toLowerCase()))
    && (!filter.internalNo || (factoryNo(ncr, detail) ?? '').toLowerCase().includes(filter.internalNo.toLowerCase()))
    && (!filter.materialNo || (materialNo(ncr, detail) ?? '').toLowerCase().includes(filter.materialNo.toLowerCase()))
}))
const materialAreas = ref(new Map<string, number>())
const summaryRows = computed(() => withScrapRates(buildScrapSummaryRows(filteredRows.value), materialAreas.value))

function resetFilters() {
  Object.assign(filters, { ncrNo: '', dateRange: [], process: '', department: '', workOrderNo: '', customerOrderNo: '', internalNo: '', materialNo: '' })
  appliedFilters.value = { ...filters, dateRange: [] }
}

async function load() {
  loading.value = true
  try {
    nonconformities.value = await qmsApi.listNonconformities()
    materialAreas.value = new Map()
    try {
      const keys = buildScrapSummaryRows(rows.value)
        .filter((row) => row.customerOrderNo && row.internalProductNo)
        .map(({ customerOrderNo, internalProductNo }) => ({ customerOrderNo, internalProductNo }))
      const totals = await qmsApi.listScrapMaterialAreas(keys)
      materialAreas.value = new Map(totals.map((item) =>
        [scrapSummaryKey(item.customerOrderNo, item.internalProductNo), Number(item.totalMaterialArea)]))
    } catch {
      ElMessage.error('总投料面积读取失败，报废率暂不可用')
    }
  } catch {
    ElMessage.error('报废汇总读取失败')
  } finally {
    loading.value = false
  }
}

onMounted(() => { void load() })
</script>

<template>
  <el-card shadow="never" class="content-card">
    <template #header><div class="card-header"><span>报废汇总表</span><div class="ncr-card-actions"><span class="helper-text">按订单编号和厂内编号汇总；按单 PCS 面积 × 数量累计后舍去至 4 位；报废率 = 报废总面积 ÷ 总投料面积</span><el-button link type="primary" @click="load">刷新</el-button></div></div></template>
    <div class="report-filter ncr-details-filter">
      <el-input v-model="filters.ncrNo" clearable placeholder="单据编号" aria-label="单据编号" />
      <el-date-picker v-model="filters.dateRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="检测开始日期" end-placeholder="检测结束日期" clearable />
      <el-input v-model="filters.process" clearable placeholder="检验工序" aria-label="检验工序" />
      <el-input v-model="filters.department" clearable placeholder="责任部门" aria-label="责任部门" />
      <el-input v-model="filters.workOrderNo" clearable placeholder="生产指令" aria-label="生产指令" />
      <el-input v-model="filters.customerOrderNo" clearable placeholder="订单编号" aria-label="订单编号" />
      <el-input v-model="filters.internalNo" clearable placeholder="厂内编号" aria-label="厂内编号" />
      <el-input v-model="filters.materialNo" clearable placeholder="料号" aria-label="料号" />
      <div class="ncr-details-filter-actions"><el-button type="primary" @click="appliedFilters = { ...filters, dateRange: [...filters.dateRange] }">查询</el-button><el-button @click="resetFilters">重置</el-button></div>
    </div>
    <paged-table :key="JSON.stringify(appliedFilters)" v-loading="loading" :data="summaryRows" empty-text="暂无报废明细" border>
      <el-table-column prop="customerOrderNo" label="订单编号" min-width="180"><template #default="{ row }">{{ row.customerOrderNo || '—' }}</template></el-table-column>
      <el-table-column prop="internalProductNo" label="厂内编号" min-width="180"><template #default="{ row }">{{ row.internalProductNo || '—' }}</template></el-table-column>
      <el-table-column prop="scrapQuantity" label="报废数量" min-width="140" align="right" />
      <el-table-column label="报废总面积 (m²)" min-width="160" align="right"><template #default="{ row }">{{ row.scrapArea.toFixed(4) }}</template></el-table-column>
      <el-table-column label="总投料面积 (m²)" min-width="170" align="right"><template #default="{ row }">{{ row.totalMaterialArea == null ? '—' : row.totalMaterialArea.toFixed(4) }}</template></el-table-column>
      <el-table-column label="报废率" min-width="130" align="right"><template #default="{ row }">{{ row.scrapRate == null ? '—' : `${row.scrapRate.toFixed(3)}%` }}</template></el-table-column>
    </paged-table>
  </el-card>
</template>
