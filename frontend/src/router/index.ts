import { createRouter, createWebHashHistory, createWebHistory } from 'vue-router'
import { accessToken } from '@/auth/oidc'
import { localSession } from '@/auth/local-session'
import { firstVisibleMenuPath, isMenuPathVisible, loadMenuAccess } from '@/navigation/menu'
import { clearChunkLoadRecovery, recoverFromChunkLoadError } from './chunkLoadRecovery'

const router = createRouter({
  history: import.meta.env.VITE_ROUTER_HASH === 'true' ? createWebHashHistory() : createWebHistory(),
  routes: [
    { path: '/', redirect: '/dashboard' },
    { path: '/login', component: () => import('@/views/LoginView.vue'), meta: { public: true, title: '登录' } },
    { path: '/dashboard', component: () => import('@/views/DashboardView.vue'), meta: { title: '质量总览' } },
    { path: '/work-orders', component: () => import('@/views/WorkOrdersView.vue'), meta: { title: '生产指令查询' } },
    { path: '/process-inspection', redirect: '/inspection' },
    { path: '/inspection', component: () => import('@/views/InspectionWorkbenchView.vue'), meta: { title: '成品测试实时监控工作台' } },
    { path: '/equipment/finished-test-summary', component: () => import('@/views/InspectionWorkbenchView.vue'), meta: { title: '成品测试汇总表', finishedTestSummary: true } },
    { path: '/inspection-configuration', component: () => import('@/views/InspectionConfigurationView.vue'), meta: { title: '检验标准配置' } },
    { path: '/inspection-templates', component: () => import('@/views/InspectionConfigurationView.vue'), meta: { title: '检验标准配置', configTab: 'templates' } },
    { path: '/inspection-rules', component: () => import('@/views/InspectionConfigurationView.vue'), meta: { title: '自动派单规则', configTab: 'rules' } },
    { path: '/nonconformities', component: () => import('@/views/NonconformityView.vue'), meta: { title: '不良品处理' } },
    { path: '/nonconformities/details', component: () => import('@/views/NonconformityDetailsView.vue'), meta: { title: '不良品明细表' } },
    { path: '/reports/scrap-summary', component: () => import('@/views/ScrapSummaryView.vue'), meta: { title: '报废汇总表' } },
    { path: '/equipment', component: () => import('@/views/EquipmentView.vue'), meta: { title: '设备台账', equipmentSection: 'ledger' } },
    { path: '/equipment/inspection', component: () => import('@/views/EquipmentView.vue'), meta: { title: '点检管理', equipmentSection: 'maintenance', maintenanceType: 'INSPECTION' } },
    { path: '/equipment/maintenance', component: () => import('@/views/EquipmentView.vue'), meta: { title: '保养管理', equipmentSection: 'maintenance', maintenanceType: 'MAINTENANCE' } },
    { path: '/equipment/repair', component: () => import('@/views/EquipmentView.vue'), meta: { title: '维修管理', equipmentSection: 'maintenance', maintenanceType: 'REPAIR' } },
    { path: '/equipment/alerts', component: () => import('@/views/EquipmentView.vue'), meta: { title: '设备告警', equipmentSection: 'alerts' } },
    { path: '/equipment/types', component: () => import('@/views/AdministrationView.vue'), meta: { title: '设备类型', adminType: 'EQUIPMENT_TYPE' } },
    { path: '/equipment/templates', component: () => import('@/views/EquipmentMaintenanceTemplateView.vue'), meta: { title: '维护项目与标准值' } },
    { path: '/equipment/gateway-mappings', component: () => import('@/views/EquipmentGatewayMappingView.vue'), meta: { title: '设备网关映射' } },
    { path: '/equipment/runtime-monitor', component: () => import('@/views/EquipmentRuntimeMonitorView.vue'), meta: { title: '设备数据接入' } },
    { path: '/reports', component: () => import('@/views/ReportsView.vue'), meta: { title: '可视化报表分析', reportSection: 'analytics' } },
    { path: '/traceability', redirect: '/analytics' },
    { path: '/analytics', component: () => import('@/views/ReportsView.vue'), meta: { title: '可视化报表分析', reportSection: 'analytics' } },
    { path: '/system/users', component: () => import('@/views/InspectionConfigurationView.vue'), meta: { title: '用户管理', configTab: 'users' } },
    { path: '/system/processes', component: () => import('@/views/InspectionConfigurationView.vue'), meta: { title: '工序与产品资料', configTab: 'master-data' } },
    { path: '/system/roles', component: () => import('@/views/AdministrationView.vue'), meta: { title: '角色权限', adminType: 'ROLE' } },
    { path: '/system/menus', component: () => import('@/views/MenuManagementView.vue'), meta: { title: '菜单管理' } },
    { path: '/system/tenants', component: () => import('@/views/TenantManagementView.vue'), meta: { title: '租户管理', platformOnly: true } },
    { path: '/system/organizations', component: () => import('@/views/AdministrationView.vue'), meta: { title: '组织机构', adminType: 'ORGANIZATION' } },
    { path: '/system/departments', component: () => import('@/views/AdministrationView.vue'), meta: { title: '部门设置', adminType: 'DEPARTMENT' } },
    { path: '/system/scrap-reasons', component: () => import('@/views/AdministrationView.vue'), meta: { title: '报废原因设置', adminType: 'SCRAP_REASON' } },
    { path: '/system/dictionaries', component: () => import('@/views/AdministrationView.vue'), meta: { title: '字典管理', adminType: 'DICTIONARY' } },
    { path: '/system-parameters', component: () => import('@/views/SystemParametersView.vue'), meta: { title: '系统参数' } },
    { path: '/system/interfaces', component: () => import('@/views/AdministrationView.vue'), meta: { title: '接口配置', adminType: 'INTERFACE' } },
    { path: '/system/approval-flow', component: () => import('@/views/AdministrationView.vue'), meta: { title: '审批流', adminType: 'APPROVAL_FLOW' } },
    { path: '/system/operation-log', component: () => import('@/views/AdministrationView.vue'), meta: { title: '操作日志', adminType: 'AUDIT_LOG' } }
  ]
})

router.beforeEach(async (to) => {
  if (to.meta.public) return true
  if (!accessToken() && !localSession()) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  const access = await loadMenuAccess(Boolean(to.meta.platformOnly))
  if (to.meta.platformOnly) {
    // Local accounts can be switched without reloading the module graph. Always reload
    // access here so a prior platform administrator's cached menu cannot grant a stale route.
    if (access?.roleCode !== 'PLATFORM_ADMIN') {
      return { path: firstVisibleMenuPath(access) ?? '/dashboard' }
    }
  }
  if (access && isMenuPathVisible(to.path, access) === false) {
    const first = firstVisibleMenuPath(access)
    if (first && first !== to.path) return { path: first }
  }
  return true
})

router.onError((error, to) => {
  const recovered = recoverFromChunkLoadError(error, {
    routeKey: to.fullPath,
    storage: window.sessionStorage,
    reload: () => window.location.reload()
  })
  if (!recovered) {
    console.error('路由加载失败', error)
    if (window.confirm('页面加载失败，是否刷新页面重试？')) window.location.reload()
  }
})

router.afterEach((to, _from, failure) => {
  if (!failure) clearChunkLoadRecovery(to.fullPath, window.sessionStorage)
})

export default router
