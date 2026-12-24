<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { qmsApi } from '@/api/qms'
import { localSession } from '@/auth/local-session'
import { authenticatedSubject } from '@/auth/oidc'
import { loadMenuAccess, menuAccess } from '@/navigation/menu'
import { formatDate, formatDateTime, statusText } from '@/utils/display-text'
import { moveColumn } from './nonconformityColumns'
import { canReviewNonconformities, reviewCandidates } from './nonconformityBatchReview'
import { finishedTestProcess, responsibleDepartmentForProcess } from './nonconformityForm'
import { excelEditIdentifiers, factoryNo, materialNo } from './nonconformityDetailDisplay'
import { truncatedScrapArea } from './scrapArea'
import ScrapImportPanel from './ScrapImportPanel.vue'
import type { ManualNonconformityInput, Nonconformity, NonconformityDetail, ProcessMaster, WorkOrder } from '@/types/qms'

const loading = ref(false)
const ncrs = ref<Nonconformity[]>([])
const saving = ref(false)
const selectedNcrs = ref<Nonconformity[]>([])
const tableVersion = ref(0)
const processes = ref<ProcessMaster[]>([])
const departments = ref<string[]>([])
const scrapReasons = ref<string[]>([])
const workOrderOptions = ref<WorkOrder[]>([])
let workOrderSearchVersion = 0
const canReview = computed(() => canReviewNonconformities(
  menuAccess.value?.roleCode ?? '', localSession()?.actor ?? authenticatedSubject() ?? ''))
const manualDialog = ref(false)
const editingNcrId = ref('')
const editingSourceType = ref('')
const manualSaving = ref(false)
const selectedDetailNcrId = ref('')
const detailListDialog = ref(false)
const selectedLine = ref<NonconformityDetail>()
const detailDialog = ref(false)
const detailSaving = ref(false)
const detailForm = reactive({ scrapQuantity: 1, scrapReason: '' })
const draggedColumn = ref('')
const filters = reactive({ ncrNo: '', dateRange: [] as string[], processName: '', department: '', status: '' })
const appliedFilters = ref({ ncrNo: '', dateRange: [] as string[], processName: '', department: '', status: '' })
const filteredNcrs = computed(() => ncrs.value.filter((ncr) => {
  const filter = appliedFilters.value
  return (!filter.ncrNo || ncr.ncrNo.toLowerCase().includes(filter.ncrNo.toLowerCase()))
    && (!filter.dateRange.length || Boolean(ncr.detectionDate && ncr.detectionDate >= filter.dateRange[0] && ncr.detectionDate <= filter.dateRange[1]))
    && (!filter.processName || (ncr.processName ?? '').includes(filter.processName))
    && (!filter.department || (ncr.responsibleDepartment ?? '').includes(filter.department))
    && (!filter.status || ncrStatusText(ncr.status) === filter.status)
}))
const ncrColumns = ref([
  { key: 'ncrNo', label: '单据编号', width: 180 },
  { key: 'detectionDate', label: '检测日期', width: 120 },
  { key: 'shiftName', label: '班次', width: 90 },
  { key: 'processName', label: '检验工序', width: 140 },
  { key: 'responsibleDepartment', label: '责任部门', width: 130 },
  { key: 'remark', label: '备注', width: 170 },
  { key: 'dispositionMethod', label: '处置方式', width: 110 },
  { key: 'sourceType', label: '创建来源', width: 130 },
  { key: 'createdAt', label: '创建日期', width: 170 },
  { key: 'reviewedBy', label: '一级审核人', width: 140 },
  { key: 'reviewedAt', label: '审核时间', width: 170 },
  { key: 'status', label: '状态', width: 110 },
  { key: 'operation', label: '操作', width: 370 }
])
const selectedDetailNcr = computed(() => ncrs.value.find((ncr) => ncr.id === selectedDetailNcrId.value))
function canEditDetail(line?: NonconformityDetail) {
  return ['OPEN', 'PENDING_REVIEW'].includes(selectedDetailNcr.value?.status ?? '')
    && ['OPEN', 'PENDING_REVIEW'].includes(line?.status ?? '')
}
const detailEditable = computed(() => canEditDetail(selectedLine.value))
const calculatedScrapArea = computed(() => selectedLine.value?.singlePcsArea == null || !Number.isInteger(detailForm.scrapQuantity)
  ? '—' : truncatedScrapArea(selectedLine.value.singlePcsArea, detailForm.scrapQuantity).toFixed(4))
type ManualLineDraft = Omit<ManualNonconformityInput['details'][number], 'layerCount' | 'singlePcsArea' | 'scrapArea'> & {
  layerCount: string; singlePcsArea: string; scrapArea: string; displayFactoryNo?: string; displayMaterialNo?: string; customerOrderNo?: string
}
const newDetail = (): ManualLineDraft => ({ workOrderNo: '', internalProductNo: '', materialNo: '', layerCount: '',
  unit: 'PCS', singlePcsArea: '', scrapQuantity: 1, scrapArea: '', scrapReason: '', remark: '', customerOrderNo: '' })
const manualForm = reactive<Omit<ManualNonconformityInput, 'details'> & { details: ManualLineDraft[] }>({
  detectionDate: formatDate(new Date()), shiftName: '', processCode: '', processName: '',
  responsibleDepartment: '测试', remark: '', dispositionMethod: 'SCRAP', details: [newDetail()]
})
async function load() {
  loading.value = true
  try {
    const ncrData = await qmsApi.listNonconformities()
    ncrs.value = ncrData
    selectedNcrs.value = []
    tableVersion.value++
    if (!ncrData.some((ncr) => ncr.id === selectedDetailNcrId.value)) selectedDetailNcrId.value = ncrData[0]?.id ?? ''
  } catch {
    ElMessage.error('不良品处置单读取失败')
  } finally {
    loading.value = false
  }
}

async function searchWorkOrders(keyword: string) {
  const version = ++workOrderSearchVersion
  try {
    const page = await qmsApi.listWorkOrders({ keyword: keyword.trim() || undefined, page: 1, pageSize: 50 })
    if (version === workOrderSearchVersion) workOrderOptions.value = page.records
  } catch {
    if (version === workOrderSearchVersion) ElMessage.error('生产指令查询失败')
  }
}

async function loadDepartments() {
  try { departments.value = await qmsApi.listDepartmentOptions() }
  catch { ElMessage.warning('部门选项读取失败') }
}

async function loadScrapReasons() {
  try { scrapReasons.value = await qmsApi.listScrapReasonOptions() }
  catch { ElMessage.warning('报废原因选项读取失败') }
}

function applyFilters() {
  selectedNcrs.value = []
  tableVersion.value++
  appliedFilters.value = { ...filters, dateRange: [...filters.dateRange] }
}

function resetFilters() {
  Object.assign(filters, { ncrNo: '', dateRange: [], processName: '', department: '', status: '' })
  applyFilters()
}

function selectProcess(code: string) {
  const process = processes.value.find((item) => item.processCode === code)
  manualForm.processName = process?.processName ?? ''
  manualForm.responsibleDepartment = responsibleDepartmentForProcess(process, code)
}

function selectManualWorkOrder(line: ManualLineDraft) {
  const order = workOrderOptions.value.find(item => item.workOrderNo === line.workOrderNo)
  line.customerOrderNo = order?.customerOrderNo || ''
  if (editingSourceType.value === 'EXCEL') line.displayFactoryNo = order?.internalProductNo || ''
  if (!order) return
  if (editingSourceType.value !== 'EXCEL') {
    line.internalProductNo = order.internalProductNo || line.internalProductNo
    line.materialNo = order.materialNo || line.materialNo
  }
  line.layerCount = order.layerCount == null ? line.layerCount : String(order.layerCount)
  line.singlePcsArea = order.singlePcsArea == null ? line.singlePcsArea : Number(order.singlePcsArea).toFixed(8)
  updateManualArea(line)
}

function updateManualArea(line: ManualLineDraft) {
  if (line.singlePcsArea && Number.isInteger(line.scrapQuantity) && line.scrapQuantity > 0)
    line.scrapArea = truncatedScrapArea(Number(line.singlePcsArea), line.scrapQuantity).toFixed(4)
}

function openManualDialog() {
  editingNcrId.value = ''
  editingSourceType.value = ''
  const fqc = finishedTestProcess(processes.value)
  Object.assign(manualForm, {
    detectionDate: formatDate(new Date()), shiftName: '', processCode: fqc?.processCode ?? '', processName: fqc?.processName ?? '',
    responsibleDepartment: responsibleDepartmentForProcess(fqc, fqc?.processCode ?? ''), remark: '', dispositionMethod: 'SCRAP', details: [newDetail()]
  })
  manualDialog.value = true
  void searchWorkOrders('')
  void loadDepartments()
  void loadScrapReasons()
}

function openEditDialog(ncr: Nonconformity) {
  editingNcrId.value = ncr.id
  editingSourceType.value = ncr.sourceType ?? ''
  Object.assign(manualForm, {
    detectionDate: ncr.detectionDate || formatDate(new Date()), shiftName: ncr.shiftName || '',
    processCode: ncr.processCode || '', processName: ncr.processName || '',
    responsibleDepartment: ncr.responsibleDepartment || '', remark: ncr.remark || '',
    dispositionMethod: ncr.dispositionMethod || 'SCRAP', batchNo: ncr.batchNo || '',
    details: ncr.details.map(line => ({
      workOrderNo: line.workOrderNo === '已删除工单' ? '' : line.workOrderNo || '',
      customerOrderNo: line.customerOrderNo || '',
      internalProductNo: line.internalProductNo || '', materialNo: line.materialNo || '',
      displayFactoryNo: factoryNo(ncr, line) || '', displayMaterialNo: materialNo(ncr, line) || '',
      layerCount: line.layerCount == null ? '' : String(line.layerCount), unit: line.unit || 'PCS',
      singlePcsArea: line.singlePcsArea == null ? '' : Number(line.singlePcsArea).toFixed(8),
      scrapQuantity: line.scrapQuantity, scrapArea: line.scrapArea == null ? '' : Number(line.scrapArea).toFixed(4),
      scrapReason: line.scrapReason || '', remark: line.remark || ''
    }))
  })
  manualDialog.value = true
  void searchWorkOrders('')
  void loadDepartments()
  void loadScrapReasons()
}

function openDetail(line: NonconformityDetail) {
  detailListDialog.value = false
  selectedLine.value = line
  detailForm.scrapQuantity = line.scrapQuantity
  detailForm.scrapReason = line.scrapReason ?? ''
  detailDialog.value = true
  void loadScrapReasons()
}

function openDetailList(ncr: Nonconformity) {
  selectedDetailNcrId.value = ncr.id
  detailListDialog.value = true
}

function reorderColumn(target: string) {
  if (!draggedColumn.value || draggedColumn.value === 'operation' || target === 'operation') return
  const from = ncrColumns.value.findIndex((column) => column.key === draggedColumn.value)
  const to = ncrColumns.value.findIndex((column) => column.key === target)
  if (from >= 0 && to >= 0) ncrColumns.value = moveColumn(ncrColumns.value, from, to)
  draggedColumn.value = ''
}

function resizeColumn(width: number, _oldWidth: number, column: { label: string }) {
  const entry = ncrColumns.value.find((item) => item.label === column.label)
  if (entry) entry.width = width
}

async function saveDetail() {
  if (!selectedDetailNcr.value || !selectedLine.value || !Number.isInteger(detailForm.scrapQuantity) || detailForm.scrapQuantity < 1) {
    ElMessage.warning('报废数量必须是大于 0 的整数')
    return
  }
  detailSaving.value = true
  try {
    await qmsApi.updateNonconformityDetail(selectedDetailNcr.value.id, selectedLine.value.id, {
      scrapQuantity: detailForm.scrapQuantity, scrapReason: detailForm.scrapReason.trim()
    })
    detailDialog.value = false
    await load()
    ElMessage.success('不良品明细已更新')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '不良品明细更新失败')
  } finally {
    detailSaving.value = false
  }
}

function dispositionText(method?: string) {
  return ({ SCRAP: '报废', REWORK: '返工', CONCESSION: '让步接收' } as Record<string, string>)[method ?? 'SCRAP'] ?? method ?? '报废'
}

async function createManualNcr() {
  if (!manualForm.detectionDate || !manualForm.processCode.trim() || !manualForm.processName.trim()) {
    ElMessage.warning('请填写检测日期、工序编码和检验工序')
    return
  }
  if (!manualForm.details.length || manualForm.details.some((line) =>
    (editingSourceType.value === 'EXCEL' ? !line.displayMaterialNo?.trim()
      : !line.workOrderNo.trim() && !line.internalProductNo.trim())
      || !Number.isInteger(line.scrapQuantity) || line.scrapQuantity < 1)) {
    ElMessage.warning(editingSourceType.value === 'EXCEL'
      ? '每条明细都需要料号和大于 0 的报废数量'
      : '每条明细都需要生产指令或厂内编号，以及大于 0 的报废数量')
    return
  }
  if (manualForm.details.some((line) => line.layerCount && (!Number.isInteger(Number(line.layerCount)) || Number(line.layerCount) < 1)
    || [line.singlePcsArea, line.scrapArea].some(value => value && (!Number.isFinite(Number(value)) || Number(value) < 0)))) {
    ElMessage.warning('层数须为正整数，面积不能为负数')
    return
  }
  manualSaving.value = true
  try {
    const payload: ManualNonconformityInput = {
      ...manualForm,
      processCode: manualForm.processCode.trim(),
      processName: manualForm.processName.trim(),
      details: manualForm.details.map(({ displayFactoryNo: _displayFactoryNo, displayMaterialNo, customerOrderNo: _customerOrderNo, ...line }) => ({ ...line,
        workOrderNo: line.workOrderNo.trim(),
        ...(editingSourceType.value === 'EXCEL'
          ? excelEditIdentifiers(line.internalProductNo, displayMaterialNo || '')
          : { internalProductNo: line.internalProductNo.trim(), materialNo: line.materialNo.trim() }),
        layerCount: line.layerCount ? Number(line.layerCount) : undefined,
        singlePcsArea: line.singlePcsArea ? Number(line.singlePcsArea) : undefined,
        scrapArea: line.scrapArea ? Number(line.scrapArea) : undefined }))
    }
    const created = editingNcrId.value
      ? await qmsApi.updateNonconformity(editingNcrId.value, payload)
      : await qmsApi.createManualNonconformity(payload)
    manualDialog.value = false
    selectedDetailNcrId.value = created.id
    await load()
    ElMessage.success(`${created.ncrNo} 已保存`)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '手工新建不良品处置单失败')
  } finally {
    manualSaving.value = false
  }
}

async function deleteNcr(ncr: Nonconformity) {
  try {
    await ElMessageBox.confirm(`删除 ${ncr.ncrNo} 及其全部明细？此操作无法撤销。`, '删除不良品处置单', {
      confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning'
    })
  } catch { return }
  saving.value = true
  try {
    await qmsApi.deleteNonconformity(ncr.id)
    await load()
    ElMessage.success('处置单已删除')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '处置单删除失败')
  } finally {
    saving.value = false
  }
}

function ncrStatusText(status: string) {
  return ['OPEN', 'PENDING_REVIEW'].includes(status) ? '未审核' : statusText(status)
}

async function approve(ncr: Nonconformity) {
  const badCount = ncr.details.reduce((sum, line) => sum + line.scrapQuantity, 0)
  try {
    await ElMessageBox.confirm(`确认审核 ${ncr.ncrNo} 的 ${badCount} 件不良品？`, '审核不良品处置单', {
      confirmButtonText: '确认审核', cancelButtonText: '取消', type: 'warning'
    })
  } catch { return }
  saving.value = true
  try {
    await qmsApi.approveDeviceDisposition(ncr.id, badCount)
    ElMessage.success('处置单已审核')
    await load()
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '处置单审核失败')
    await load()
  } finally {
    saving.value = false
  }
}

async function revokeApproval(ncr: Nonconformity) {
  try {
    await ElMessageBox.confirm(`撤销 ${ncr.ncrNo} 的审核后，可修改生产指令等明细，修改后需要重新审核。确认撤销？`, '撤销审核', {
      confirmButtonText: '确认撤销', cancelButtonText: '取消', type: 'warning'
    })
  } catch { return }
  saving.value = true
  try {
    const reopened = await qmsApi.revokeNonconformityApproval(ncr.id)
    await load()
    openEditDialog(reopened)
    ElMessage.success('审核已撤销，请修改后保存并重新审核')
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '撤销审核失败')
    await load()
  } finally {
    saving.value = false
  }
}

async function approveSelected() {
  const candidates = reviewCandidates(selectedNcrs.value)
  if (!canReview.value || !candidates.length) return
  try {
    await ElMessageBox.confirm(`确认审核所选 ${candidates.length} 张报废单、共 ${candidates.reduce((sum, ncr) => sum + ncr.badCount, 0)} 件不良品？`, '批量审核报废单', {
      confirmButtonText: '确认审核', cancelButtonText: '取消', type: 'warning'
    })
  } catch { return }
  saving.value = true
  try {
    const results = await Promise.allSettled(candidates.map(ncr => qmsApi.approveDeviceDisposition(ncr.id, ncr.badCount)))
    const failures = results.flatMap((result, index) => result.status === 'rejected'
      ? [`${candidates[index].ncrNo}：${result.reason instanceof Error ? result.reason.message : '审核失败'}`] : [])
    await load()
    if (failures.length) ElMessage.error(`成功 ${candidates.length - failures.length} 张，失败 ${failures.length} 张。${failures.slice(0, 3).join('；')}${failures.length > 3 ? '；其余失败请刷新后重试' : ''}`)
    else ElMessage.success(`已审核 ${candidates.length} 张报废单`)
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  void loadMenuAccess()
  void load()
  void qmsApi.listProcesses()
    .then((data) => { processes.value = data.filter((process) => process.status === 'ACTIVE') })
    .catch(() => ElMessage.warning('工序选项读取失败'))
  void loadDepartments()
  void loadScrapReasons()
})
</script>

<template>
  <section class="page-stack">
    <el-card shadow="never" class="content-card" v-loading="loading">
      <template #header><div class="card-header"><span>不良品处置单</span><div class="ncr-card-actions"><el-button type="primary" @click="openManualDialog">新增</el-button><ScrapImportPanel @imported="load" /><el-button v-if="canReview" type="primary" :disabled="!selectedNcrs.length || saving" :loading="saving" @click="approveSelected">批量审核{{ selectedNcrs.length ? `（${selectedNcrs.length}）` : '' }}</el-button><el-button link type="primary" @click="load">刷新</el-button></div></div></template>
      <div class="report-filter ncr-list-filter">
        <el-input v-model="filters.ncrNo" clearable placeholder="单据编号" aria-label="单据编号" />
        <el-date-picker v-model="filters.dateRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="检测开始日期" end-placeholder="检测结束日期" clearable />
        <el-input v-model="filters.processName" clearable placeholder="检验工序" aria-label="检验工序" />
        <el-input v-model="filters.department" clearable placeholder="责任部门" aria-label="责任部门" />
        <el-select v-model="filters.status" clearable placeholder="状态" aria-label="状态"><el-option label="未审核" value="未审核" /><el-option label="已审核" value="已审核" /><el-option label="CAPA 处理中" value="CAPA 处理中" /><el-option label="已关闭" value="已关闭" /></el-select>
        <el-button type="primary" @click="applyFilters">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>
      <paged-table :key="JSON.stringify(appliedFilters) + ncrColumns.map(column => column.key).join(',') + tableVersion" :data="filteredNcrs" empty-text="暂无不良品处置单" border max-height="600" @header-dragend="resizeColumn" @selection-change="selectedNcrs = $event">
        <el-table-column v-if="canReview" type="selection" width="55" :selectable="(row: Nonconformity) => ['OPEN', 'PENDING_REVIEW'].includes(row.status)" />
        <el-table-column v-for="column in ncrColumns" :key="column.key" :label="column.label" :width="column.width" :fixed="column.key === 'operation' ? 'right' : undefined" :show-overflow-tooltip="['remark', 'responsibleDepartment'].includes(column.key)">
          <template #header><span :draggable="column.key !== 'operation'" :title="column.key === 'operation' ? '' : '拖动表头调整顺序，拖动列边缘调整宽度'" @dragstart="draggedColumn = column.key" @dragover.prevent @drop.prevent="reorderColumn(column.key)" @dragend="draggedColumn = ''">{{ column.label }}</span></template>
          <template #default="scope">
            <template v-if="column.key === 'ncrNo'">{{ scope.row.ncrNo }}</template>
            <template v-else-if="column.key === 'detectionDate'">{{ formatDate(scope.row.detectionDate) }}</template>
            <template v-else-if="column.key === 'shiftName'">{{ scope.row.shiftName || '—' }}</template>
            <template v-else-if="column.key === 'processName'">{{ scope.row.processName || '—' }}</template>
            <template v-else-if="column.key === 'responsibleDepartment'">{{ scope.row.responsibleDepartment || '—' }}</template>
            <template v-else-if="column.key === 'remark'">{{ scope.row.remark || '—' }}</template>
            <template v-else-if="column.key === 'dispositionMethod'">{{ dispositionText(scope.row.dispositionMethod) }}</template>
            <template v-else-if="column.key === 'sourceType'">{{ scope.row.sourceType === 'DEVICE' ? '系统自动生成' : (scope.row.initiatedBy || '—') }}</template>
            <template v-else-if="column.key === 'createdAt'">{{ formatDateTime(scope.row.createdAt) }}</template>
            <template v-else-if="column.key === 'reviewedBy'">{{ scope.row.reviewedBy || (['OPEN', 'PENDING_REVIEW'].includes(scope.row.status) ? '待审核' : '—') }}</template>
            <template v-else-if="column.key === 'reviewedAt'">{{ formatDateTime(scope.row.reviewedAt) }}</template>
            <el-tag v-else-if="column.key === 'status'" :type="['APPROVED', 'CLOSED'].includes(scope.row.status) ? 'success' : 'warning'">{{ ncrStatusText(scope.row.status) }}</el-tag>
            <template v-else-if="column.key === 'operation'"><el-button type="primary" link @click="openDetailList(scope.row)">查看明细</el-button><el-button v-if="['OPEN', 'PENDING_REVIEW'].includes(scope.row.status)" type="primary" link :disabled="saving" @click="openEditDialog(scope.row)">编辑</el-button><el-button v-if="['OPEN', 'PENDING_REVIEW'].includes(scope.row.status)" type="danger" link :disabled="saving" @click="deleteNcr(scope.row)">删除</el-button><span v-if="['OPEN', 'PENDING_REVIEW'].includes(scope.row.status)" :title="canReview ? '' : '仅管理员或宋少帅可审核'"><el-button type="primary" link :disabled="!canReview || saving" @click="approve(scope.row)">审核</el-button></span><el-button v-if="scope.row.status === 'APPROVED' && scope.row.sourceType !== 'DEVICE' && canReview" type="warning" link :disabled="saving" @click="revokeApproval(scope.row)">撤销审核</el-button></template>
          </template>
        </el-table-column>
      </paged-table>
    </el-card>

    <el-dialog v-model="detailListDialog" :title="`不良品明细 · ${selectedDetailNcr?.ncrNo || ''}`" width="min(1300px, 96vw)">
      <paged-table :key="selectedDetailNcrId" :data="selectedDetailNcr?.details ?? []" empty-text="暂无不良品明细">
        <el-table-column prop="workOrderNo" label="生产指令" min-width="155" />
        <el-table-column label="厂内编号" min-width="165"><template #default="scope">{{ factoryNo(selectedDetailNcr, scope.row) || '—' }}</template></el-table-column>
        <el-table-column label="料号" min-width="125"><template #default="scope">{{ materialNo(selectedDetailNcr, scope.row) || '—' }}</template></el-table-column>
        <el-table-column label="层数" min-width="75"><template #default="scope">{{ scope.row.layerCount ?? '—' }}</template></el-table-column>
        <el-table-column prop="processName" label="工序" min-width="125" />
        <el-table-column prop="unit" label="单位" min-width="75" />
        <el-table-column prop="singlePcsArea" label="单 PCS 面积" min-width="145"><template #default="scope">{{ scope.row.singlePcsArea == null ? '—' : Number(scope.row.singlePcsArea).toFixed(8) }}</template></el-table-column>
        <el-table-column prop="scrapQuantity" label="报废数量" min-width="105" align="right" />
        <el-table-column prop="scrapArea" label="报废总面积" min-width="120" align="right"><template #default="scope">{{ scope.row.scrapArea == null ? '—' : Number(scope.row.scrapArea).toFixed(4) }}</template></el-table-column>
        <el-table-column prop="scrapReason" label="报废原因" min-width="170" show-overflow-tooltip><template #default="scope">{{ scope.row.scrapReason || '—' }}</template></el-table-column>
        <el-table-column prop="remark" label="备注" min-width="150" show-overflow-tooltip><template #default="scope">{{ scope.row.remark || '—' }}</template></el-table-column>
        <el-table-column label="状态" min-width="100"><template #default="scope">{{ statusText(scope.row.status) }}</template></el-table-column>
        <el-table-column label="操作" width="85" fixed="right"><template #default="scope"><el-button link type="primary" @click="openDetail(scope.row)">{{ canEditDetail(scope.row) ? '编辑' : '查看' }}</el-button></template></el-table-column>
      </paged-table>
    </el-dialog>

    <el-dialog v-model="detailDialog" title="不良品明细" width="min(650px, 94vw)" @closed="detailListDialog = true">
      <el-descriptions v-if="selectedLine" :column="2" border>
        <el-descriptions-item label="生产指令">{{ selectedLine.workOrderNo }}</el-descriptions-item>
        <el-descriptions-item label="订单编号">{{ selectedLine.customerOrderNo || '—' }}</el-descriptions-item>
        <el-descriptions-item label="厂内编号">{{ factoryNo(selectedDetailNcr, selectedLine) || '—' }}</el-descriptions-item>
        <el-descriptions-item label="料号">{{ materialNo(selectedDetailNcr, selectedLine) || '—' }}</el-descriptions-item>
        <el-descriptions-item label="层数">{{ selectedLine.layerCount ?? '—' }}</el-descriptions-item>
        <el-descriptions-item label="工序">{{ selectedLine.processName }}</el-descriptions-item>
        <el-descriptions-item label="单位">{{ selectedLine.unit }}</el-descriptions-item>
        <el-descriptions-item label="单 PCS 面积">{{ selectedLine.singlePcsArea == null ? '—' : Number(selectedLine.singlePcsArea).toFixed(8) }}</el-descriptions-item>
        <el-descriptions-item label="报废数量"><el-input-number v-if="detailEditable" v-model="detailForm.scrapQuantity" :min="1" :precision="0" /><template v-else>{{ selectedLine.scrapQuantity }}</template></el-descriptions-item>
        <el-descriptions-item label="报废总面积">{{ detailEditable ? calculatedScrapArea : (selectedLine.scrapArea == null ? '—' : Number(selectedLine.scrapArea).toFixed(4)) }}</el-descriptions-item>
        <el-descriptions-item label="报废原因" :span="2"><el-select v-if="detailEditable" v-model="detailForm.scrapReason" filterable clearable placeholder="选择报废原因" class="full-width"><el-option v-for="reason in scrapReasons" :key="reason" :label="reason" :value="reason" /></el-select><template v-else>{{ selectedLine.scrapReason || '—' }}</template></el-descriptions-item>
        <el-descriptions-item label="备注" :span="2">{{ selectedLine.remark || '—' }}</el-descriptions-item>
      </el-descriptions>
      <template v-if="detailEditable" #footer><el-button @click="detailDialog = false">取消</el-button><el-button type="primary" :loading="detailSaving" @click="saveDetail">保存</el-button></template>
    </el-dialog>

    <el-dialog v-model="manualDialog" :title="editingNcrId ? '编辑不良品处置单' : '新增不良品处置单'" width="min(1120px, 94vw)" top="5vh" destroy-on-close>
      <el-form :model="manualForm" label-position="top">
        <div class="form-grid">
          <el-form-item label="检测日期" required><el-date-picker v-model="manualForm.detectionDate" type="date" value-format="YYYY-MM-DD" class="full-width" /></el-form-item>
          <el-form-item label="班次"><el-input v-model="manualForm.shiftName" placeholder="如白班" /></el-form-item>
          <el-form-item label="检验工序" required><el-select v-model="manualForm.processCode" filterable placeholder="请选择检验工序" class="full-width" @change="selectProcess"><el-option v-for="process in processes" :key="process.id" :label="process.processName" :value="process.processCode" /></el-select></el-form-item>
          <el-form-item label="责任部门"><el-select v-model="manualForm.responsibleDepartment" filterable clearable placeholder="请选择责任部门" class="full-width"><el-option v-for="department in departments" :key="department" :label="department" :value="department" /></el-select></el-form-item>
          <el-form-item label="处置方式"><el-select v-model="manualForm.dispositionMethod" class="full-width"><el-option label="报废" value="SCRAP" /><el-option label="返工" value="REWORK" /><el-option label="让步接收" value="CONCESSION" /></el-select></el-form-item>
          <el-form-item label="备注"><el-input v-model="manualForm.remark" /></el-form-item>
        </div>
        <div class="item-editor-header"><strong>明细行</strong><el-button link type="primary" @click="manualForm.details.push(newDetail())">+ 添加明细</el-button></div>
        <div class="ncr-detail-editor-scroll">
          <div class="ncr-detail-editor ncr-detail-editor-header"><span>生产指令</span><span>订单编号</span><span>厂内编号{{ editingSourceType === 'EXCEL' ? '' : ' *' }}</span><span>料号{{ editingSourceType === 'EXCEL' ? ' *' : '' }}</span><span>层数</span><span>单位</span><span>单 PCS 面积</span><span>报废数量 *</span><span>报废总面积</span><span>报废原因</span><span>备注</span><span>操作</span></div>
          <div v-for="(line, index) in manualForm.details" :key="index" class="ncr-detail-editor">
            <el-select v-model="line.workOrderNo" filterable remote clearable :remote-method="searchWorkOrders" placeholder="可选生产指令" @change="selectManualWorkOrder(line)"><el-option v-for="order in workOrderOptions" :key="order.id" :label="`${order.workOrderNo} · ${order.internalProductNo || '无厂内编号'}`" :value="order.workOrderNo" /></el-select>
            <el-input :model-value="line.customerOrderNo || ''" disabled placeholder="随生产指令带入" />
            <el-input v-if="editingSourceType === 'EXCEL'" :model-value="line.displayFactoryNo" disabled placeholder="未关联生产指令" />
            <el-input v-else v-model="line.internalProductNo" placeholder="厂内编号" />
            <el-input v-if="editingSourceType === 'EXCEL'" v-model="line.displayMaterialNo" placeholder="料号" />
            <el-input v-else v-model="line.materialNo" placeholder="料号" />
            <el-input v-model="line.layerCount" type="number" min="1" step="1" placeholder="层数" />
            <el-input v-model="line.unit" placeholder="单位" />
            <el-input v-model="line.singlePcsArea" type="number" min="0" step="0.00000001" :disabled="!!line.workOrderNo" placeholder="单 PCS 面积" @change="updateManualArea(line)" />
            <el-input-number v-model="line.scrapQuantity" :min="1" class="full-width" @change="updateManualArea(line)" />
            <el-input v-model="line.scrapArea" type="number" min="0" step="0.0001" placeholder="自动计算" />
            <el-select v-model="line.scrapReason" filterable clearable placeholder="选择报废原因"><el-option v-for="reason in scrapReasons" :key="reason" :label="reason" :value="reason" /></el-select>
            <el-input v-model="line.remark" placeholder="备注" />
            <el-button link type="danger" :disabled="manualForm.details.length === 1" @click="manualForm.details.splice(index, 1)">移除</el-button>
          </div>
        </div>
        <p class="helper-text">{{ editingSourceType === 'EXCEL' ? '厂内编号随关联的生产指令带入，料号取导入数据。' : '生产指令可选；未选择时填写厂内编号。' }}未填写报废总面积时按单 PCS 面积 × 报废数量计算。</p>
      </el-form>
      <template #footer><el-button @click="manualDialog = false">取消</el-button><el-button type="primary" :loading="manualSaving" @click="createManualNcr">保存处置单</el-button></template>
    </el-dialog>

  </section>
</template>
