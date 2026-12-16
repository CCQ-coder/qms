<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { qmsApi } from '@/api/qms'
import type { ScrapAnalysisMonth } from '@/types/qms'
import { buildScrapAnalysisRows, displayScrapAnalysis, scrapDepartments } from './scrapAnalysis'

const months = ref<ScrapAnalysisMonth[]>([])
const loading = ref(false)
const error = ref(false)
const rows = computed(() => buildScrapAnalysisRows(months.value))

onMounted(async () => {
  loading.value = true
  try { months.value = await qmsApi.listScrapAnalysis() }
  catch { error.value = true; ElMessage.error('报废统计分析读取失败') }
  finally { loading.value = false }
})
</script>

<template>
  <el-card shadow="never" class="content-card" style="margin-top: 16px">
    <template #header><div class="card-header"><span>报废统计分析表</span></div></template>
    <el-alert v-if="error" title="报废统计分析读取失败，请稍后刷新页面" type="error" :closable="false" />
    <el-table v-else v-loading="loading" :data="rows" border empty-text="暂无报废或成品入库数据" max-height="640">
      <el-table-column prop="label" label="工序" min-width="175" fixed="left" />
      <el-table-column v-for="department in scrapDepartments" :key="department" :label="department" min-width="105" align="right">
        <template #default="scope">{{ displayScrapAnalysis(scope.row, department) }}</template>
      </el-table-column>
      <el-table-column label="总合计" min-width="115" align="right" fixed="right">
        <template #default="scope">{{ displayScrapAnalysis(scope.row, '总合计') }}</template>
      </el-table-column>
    </el-table>
  </el-card>
</template>
