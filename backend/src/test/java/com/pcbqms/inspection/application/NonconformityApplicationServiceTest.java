package com.pcbqms.inspection.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pcbqms.access.application.InspectionAccessScopeService;
import com.pcbqms.administration.domain.AdministrationAuditLog;
import com.pcbqms.administration.infrastructure.persistence.AdministrationAuditLogMapper;
import com.pcbqms.equipment.application.FinishedTestDeviceSummaryService;
import com.pcbqms.common.tenancy.TenantContext;
import com.pcbqms.inspection.api.CloseCapaRequest;
import com.pcbqms.inspection.api.CreateCapaRequest;
import com.pcbqms.inspection.api.CreateNonconformityRequest;
import com.pcbqms.inspection.api.CreateManualNonconformityRequest;
import com.pcbqms.inspection.api.CreateNonconformityDetailRequest;
import com.pcbqms.inspection.api.UpdateNonconformityDetailRequest;
import com.pcbqms.inspection.domain.InspectionRecord;
import com.pcbqms.inspection.domain.InspectionTask;
import com.pcbqms.inspection.domain.Nonconformity;
import com.pcbqms.inspection.domain.NonconformityDetail;
import com.pcbqms.inspection.infrastructure.persistence.CapaMapper;
import com.pcbqms.inspection.infrastructure.persistence.InspectionRecordMapper;
import com.pcbqms.inspection.infrastructure.persistence.InspectionTaskMapper;
import com.pcbqms.inspection.infrastructure.persistence.NonconformityMapper;
import com.pcbqms.inspection.infrastructure.persistence.NonconformityDetailMapper;
import com.pcbqms.workorder.domain.ProductionBatch;
import com.pcbqms.workorder.domain.WorkOrder;
import com.pcbqms.workorder.infrastructure.persistence.ProductionBatchMapper;
import com.pcbqms.workorder.infrastructure.persistence.WorkOrderMapper;
import java.util.List;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.Set;
import org.springframework.security.access.AccessDeniedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class NonconformityApplicationServiceTest {
    @Mock private NonconformityMapper nonconformityMapper;
    @Mock private NonconformityDetailMapper nonconformityDetailMapper;
    @Mock private CapaMapper capaMapper;
    @Mock private InspectionRecordMapper inspectionRecordMapper;
    @Mock private InspectionTaskMapper inspectionTaskMapper;
    @Mock private InspectionAccessScopeService inspectionAccessScopeService;
    @Mock private WorkOrderMapper workOrderMapper;
    @Mock private ProductionBatchMapper productionBatchMapper;
    @Mock private AdministrationAuditLogMapper administrationAuditLogMapper;

    @AfterEach
    void clearTenantContext() {
        TenantContext.clear();
    }

    @Test
    void createsDeviceDispositionForUnreviewedBadBoards() {
        TenantContext.set("customer-a", "admin");
        WorkOrder order = new WorkOrder();
        order.setId("order-1");
        order.setTenantCode("customer-a");
        order.setWorkOrderNo("WO-1");
        when(workOrderMapper.selectOne(any())).thenReturn(order);
        when(nonconformityMapper.selectList(any())).thenReturn(List.of());
        var summary = new FinishedTestDeviceSummaryService.Summary(LocalDate.of(2026, 11, 3),
            "WO-1", "42379", "42379", 10, 7, 3, 70);

        service().syncDeviceDefects(List.of(summary));

        ArgumentCaptor<Nonconformity> ncr = ArgumentCaptor.forClass(Nonconformity.class);
        ArgumentCaptor<NonconformityDetail> detail = ArgumentCaptor.forClass(NonconformityDetail.class);
        verify(nonconformityMapper).insert(ncr.capture());
        verify(nonconformityDetailMapper).insert(detail.capture());
        assertThat(ncr.getValue().getStatus()).isEqualTo("PENDING_REVIEW");
        assertThat(ncr.getValue().getSourceType()).isEqualTo("DEVICE");
        assertThat(ncr.getValue().getResponsibleDepartment()).isEqualTo("测试");
        assertThat(detail.getValue().getScrapQuantity()).isEqualTo(3);
        assertThat(detail.getValue().getStatus()).isEqualTo("PENDING_REVIEW");
    }

    @Test
    void approvalRequiresSupervisorAndPreservesReviewedCount() {
        TenantContext.set("customer-a", "reviewer");
        Nonconformity ncr = new Nonconformity();
        ncr.setId("ncr-1");
        ncr.setTenantCode("customer-a");
        ncr.setSourceType("DEVICE");
        ncr.setStatus("PENDING_REVIEW");
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);

        NonconformityDetail detail = new NonconformityDetail();
        detail.setScrapQuantity(3);
        when(nonconformityDetailMapper.selectList(any())).thenReturn(List.of(detail));

        service().approveDeviceDisposition("ncr-1", 3);

        assertThat(ncr.getStatus()).isEqualTo("APPROVED");
        assertThat(ncr.getReviewedBy()).isEqualTo("reviewer");
        assertThat(ncr.getReviewedAt()).isNotNull();
        verify(inspectionAccessScopeService).requireSupervisorOrAdministrator();
        verify(nonconformityMapper).updateById(ncr);
    }

    @Test
    void approvalRejectsAStaleQuantityAfterDeviceCountsChange() {
        TenantContext.set("customer-a", "reviewer");
        Nonconformity ncr = new Nonconformity();
        ncr.setId("ncr-1");
        ncr.setTenantCode("customer-a");
        ncr.setSourceType("DEVICE");
        ncr.setStatus("PENDING_REVIEW");
        NonconformityDetail detail = new NonconformityDetail();
        detail.setScrapQuantity(4);
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        when(nonconformityDetailMapper.selectList(any())).thenReturn(List.of(detail));

        assertThatThrownBy(() -> service().approveDeviceDisposition("ncr-1", 3))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("数量已变化");
        verify(nonconformityMapper, never()).updateById(any(Nonconformity.class));
    }

    @Test
    void gySupervisorApprovalIsLimitedToSongShaoshuaiAndKeepsImportIdentity() {
        TenantContext.set("customer-b", "other-supervisor");
        when(inspectionAccessScopeService.currentAccess()).thenReturn(
            new InspectionAccessScopeService.InspectionAccess("other-supervisor", "SUPERVISOR", true, Set.of()));
        assertThatThrownBy(() -> service().approveDeviceDisposition("ncr-1", 3))
            .isInstanceOf(AccessDeniedException.class).hasMessageContaining("宋少帅");
        TenantContext.set("customer-b", "宋少帅");
        Nonconformity ncr = new Nonconformity();
        ncr.setId("ncr-1");
        ncr.setTenantCode("customer-b");
        ncr.setStatus("OPEN");
        ncr.setSourceType("EXCEL");
        ncr.setSourceGroupKey("scrap:document-1:2");
        NonconformityDetail detail = new NonconformityDetail();
        detail.setScrapQuantity(3);
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        when(nonconformityDetailMapper.selectList(any())).thenReturn(List.of(detail));

        service().approveDeviceDisposition("ncr-1", 3);

        assertThat(ncr.getStatus()).isEqualTo("APPROVED");
        assertThat(ncr.getReviewedBy()).isEqualTo("宋少帅");
        assertThat(ncr.getSourceGroupKey()).isEqualTo("scrap:document-1:2");
        verify(inspectionAccessScopeService, org.mockito.Mockito.times(2)).requireSupervisorOrAdministrator();
        verify(nonconformityDetailMapper).update(any(), any());
    }

    @Test
    void revokeApprovalReopensImportedScrapAndClearsReviewMetadata() {
        TenantContext.set("customer-b", "宋少帅");
        Nonconformity ncr = nonconformity("ncr-1", null);
        ncr.setTenantCode("customer-b");
        ncr.setStatus("APPROVED");
        ncr.setSourceType("EXCEL");
        ncr.setProcessCode("FQC");
        ncr.setReviewedBy("宋少帅");
        ncr.setReviewedAt(java.time.LocalDateTime.now());
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        when(nonconformityDetailMapper.selectList(any())).thenReturn(List.of());

        var reopened = service().revokeApproval("ncr-1");

        assertThat(reopened.status()).isEqualTo("OPEN");
        assertThat(reopened.reviewedBy()).isNull();
        assertThat(reopened.reviewedAt()).isNull();
        verify(nonconformityDetailMapper).update(any(), any());
        verify(administrationAuditLogMapper).insert(any(AdministrationAuditLog.class));
    }

    @Test
    void revokeApprovalRejectsCapaAndNonApprovedSheets() {
        TenantContext.set("customer-b", "宋少帅");
        Nonconformity ncr = nonconformity("ncr-1", null);
        ncr.setTenantCode("customer-b");
        ncr.setStatus("APPROVED");
        ncr.setSourceType("EXCEL");
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        when(capaMapper.selectCount(any())).thenReturn(1L);
        assertThatThrownBy(() -> service().revokeApproval("ncr-1"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("CAPA");
        ncr.setStatus("OPEN");
        assertThatThrownBy(() -> service().revokeApproval("ncr-1"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("已审核");
        verify(nonconformityMapper, never()).updateById(any(Nonconformity.class));
    }

    @Test
    void gyPlatformAdministratorCanApproveImportedScrap() {
        TenantContext.set("customer-b", "admin");
        when(inspectionAccessScopeService.currentAccess()).thenReturn(
            new InspectionAccessScopeService.InspectionAccess("admin", "PLATFORM_ADMIN", true, Set.of()));
        Nonconformity ncr = new Nonconformity();
        ncr.setId("ncr-1");
        ncr.setTenantCode("customer-b");
        ncr.setStatus("OPEN");
        ncr.setSourceType("EXCEL");
        NonconformityDetail detail = new NonconformityDetail();
        detail.setScrapQuantity(3);
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        when(nonconformityDetailMapper.selectList(any())).thenReturn(List.of(detail));

        service().approveDeviceDisposition("ncr-1", 3);

        assertThat(ncr.getStatus()).isEqualTo("APPROVED");
        assertThat(ncr.getReviewedBy()).isEqualTo("admin");
    }

    @Test
    void unreviewedExcelCanBeEditedAndDeletedButReviewedCannot() {
        TenantContext.set("customer-b", "operator");
        Nonconformity ncr = new Nonconformity();
        ncr.setId("ncr-1");
        ncr.setTenantCode("customer-b");
        ncr.setStatus("OPEN");
        ncr.setSourceType("EXCEL");
        ncr.setProcessCode("FQC");
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        var request = new CreateManualNonconformityRequest(LocalDate.of(2026, 11, 9), "", "FQC", "测试",
            "阻焊", "修改", "SCRAP", null, List.of(
                new CreateNonconformityDetailRequest(null, "PCS", 2, "擦花", "", "31281", "31281", 4, null, null)));

        var edited = service().updateNonconformity("ncr-1", request);
        assertThat(edited.details()).hasSize(1);
        assertThat(edited.details().getFirst().scrapQuantity()).isEqualTo(2);
        assertThat(ncr.getRemark()).isEqualTo("修改");
        verify(nonconformityDetailMapper).delete(any());
        verify(nonconformityDetailMapper).insert(any(NonconformityDetail.class));

        service().deleteNonconformity("ncr-1");
        verify(nonconformityMapper).deleteById("ncr-1");

        ncr.setStatus("APPROVED");
        assertThatThrownBy(() -> service().deleteNonconformity("ncr-1"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("已审核");
    }

    @Test
    void linkedCapaBlocksDeletionAndNumberingUsesHighestRemainingNumber() {
        TenantContext.set("customer-a", "operator");
        Nonconformity ncr = nonconformity("ncr-1", null);
        ncr.setStatus("OPEN");
        ncr.setProcessCode("FQC");
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        when(capaMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service().deleteNonconformity("ncr-1"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("CAPA");
        verify(nonconformityMapper, never()).deleteById("ncr-1");

        Nonconformity latest = new Nonconformity();
        latest.setNcrNo("NCR-" + LocalDate.now().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + "-0185");
        when(nonconformityMapper.selectList(any())).thenReturn(List.of(latest));
        var request = new CreateManualNonconformityRequest(LocalDate.now(), "", "FQC", "测试",
            "阻焊", "", "SCRAP", null, List.of(
                new CreateNonconformityDetailRequest(null, "PCS", 1, "擦花", "", "31281", null, null, null, null)));

        assertThat(service().createManualNonconformity(request).ncrNo()).endsWith("-0186");
    }

    @Test
    void editingImportedScrapCannotAttachLaterOrDifferentWorkOrder() {
        TenantContext.set("customer-a", "operator");
        Nonconformity ncr = nonconformity("ncr-1", null);
        ncr.setStatus("OPEN");
        ncr.setSourceType("EXCEL");
        ncr.setProcessCode("FQC");
        WorkOrder order = new WorkOrder();
        order.setTenantCode("customer-a");
        order.setWorkOrderNo("WO-1");
        order.setInternalProductNo("31281");
        order.setInputDate(LocalDate.of(2026, 11, 10));
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        when(workOrderMapper.selectOne(any())).thenReturn(order);
        var detail = new CreateNonconformityDetailRequest("WO-1", "PCS", 2, "擦花", "", "31281", "31281", null, null, null);
        var request = new CreateManualNonconformityRequest(LocalDate.of(2026, 11, 9), "", "FQC", "测试",
            "阻焊", "", "SCRAP", null, List.of(detail));

        assertThatThrownBy(() -> service().updateNonconformity("ncr-1", request))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("输入时间");
        order.setInputDate(LocalDate.of(2026, 11, 8));
        var wrongNumber = new CreateManualNonconformityRequest(LocalDate.of(2026, 11, 9), "", "FQC", "测试",
            "阻焊", "", "SCRAP", null, List.of(
                new CreateNonconformityDetailRequest("WO-1", "PCS", 2, "擦花", "", "99999", "99999", null, null, null)));
        assertThatThrownBy(() -> service().updateNonconformity("ncr-1", wrongNumber))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("厂内编号");
        verify(nonconformityMapper, never()).updateById(any(Nonconformity.class));
    }

    @Test
    void correctedImportedMaterialCanBindAProductionOrderDespiteStaleExcelKey() {
        TenantContext.set("customer-b", "operator");
        Nonconformity ncr = nonconformity("ncr-1", null);
        ncr.setTenantCode("customer-b");
        ncr.setStatus("OPEN");
        ncr.setSourceType("EXCEL");
        ncr.setProcessCode("FQC");
        WorkOrder order = new WorkOrder();
        order.setId("order-1");
        order.setTenantCode("customer-b");
        order.setWorkOrderNo("26120260");
        order.setInternalProductNo("02PT45145A01");
        order.setInputDate(LocalDate.of(2026, 11, 8));
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        when(workOrderMapper.selectOne(any())).thenReturn(order);
        var request = new CreateManualNonconformityRequest(LocalDate.of(2026, 11, 9), "", "FQC", "测试",
            "线路", "", "SCRAP", null, List.of(
                new CreateNonconformityDetailRequest("26120260", "PCS", 1, "", "", "45144", "45145", 2, null, null)));

        var updated = service().updateNonconformity("ncr-1", request);

        assertThat(updated.details()).hasSize(1);
        ArgumentCaptor<NonconformityDetail> detail = ArgumentCaptor.forClass(NonconformityDetail.class);
        verify(nonconformityDetailMapper).insert(detail.capture());
        assertThat(detail.getValue().getInternalProductNo()).isEqualTo("45145");
        assertThat(detail.getValue().getWorkOrderId()).isEqualTo("order-1");
    }

    @Test
    void updatesPendingDetailAndRecalculatesArea() {
        TenantContext.set("customer-a", "tester.a");
        Nonconformity ncr = nonconformity("ncr-1", null);
        ncr.setStatus("PENDING_REVIEW");
        ncr.setProcessCode("FQC");
        NonconformityDetail detail = new NonconformityDetail();
        detail.setId("detail-1");
        detail.setTenantCode("customer-a");
        detail.setNonconformityId("ncr-1");
        detail.setStatus("PENDING_REVIEW");
        detail.setSinglePcsArea(new BigDecimal("0.25"));
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        when(nonconformityDetailMapper.selectById("detail-1")).thenReturn(detail);

        service().updateDetail("ncr-1", "detail-1", new UpdateNonconformityDetailRequest(4, "板边破损"));

        assertThat(detail.getScrapQuantity()).isEqualTo(4);
        assertThat(detail.getScrapArea()).isEqualByComparingTo("1.00");
        assertThat(detail.getScrapReason()).isEqualTo("板边破损");
        assertThat(detail.getManuallyAdjusted()).isTrue();
        verify(nonconformityDetailMapper).updateById(detail);
    }

    @Test
    void reviewedDetailCannotBeChanged() {
        TenantContext.set("customer-a", "tester.a");
        Nonconformity ncr = nonconformity("ncr-1", null);
        ncr.setStatus("APPROVED");
        ncr.setProcessCode("FQC");
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);

        assertThatThrownBy(() -> service().updateDetail("ncr-1", "detail-1",
            new UpdateNonconformityDetailRequest(4, "板边破损")))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("审核");
        verifyNoInteractions(nonconformityDetailMapper);
    }

    @Test
    void cancelsUnreviewedDeviceDispositionWhenItsSourceCountsMoveAway() {
        TenantContext.set("customer-a", "admin");
        Nonconformity pending = new Nonconformity();
        pending.setId("ncr-1");
        pending.setTenantCode("customer-a");
        pending.setStatus("PENDING_REVIEW");
        pending.setSourceGroupKey("2026-11-03:order-1");
        when(nonconformityMapper.selectList(any())).thenReturn(List.of(pending));

        service().syncDeviceDefects(List.of());

        assertThat(pending.getStatus()).isEqualTo("CANCELLED");
        assertThat(pending.getSourceGroupKey()).isNull();
        verify(nonconformityMapper).updateById(pending);
    }

    @Test
    void deviceSyncPreservesManuallyAdjustedPendingQuantity() {
        TenantContext.set("customer-a", "admin");
        WorkOrder order = new WorkOrder();
        order.setId("order-1");
        order.setTenantCode("customer-a");
        order.setWorkOrderNo("WO-1");
        Nonconformity pending = nonconformity("ncr-1", null);
        pending.setSourceType("DEVICE");
        pending.setStatus("PENDING_REVIEW");
        pending.setWorkOrderId("order-1");
        pending.setSourceGroupKey("2026-11-03:order-1");
        NonconformityDetail detail = new NonconformityDetail();
        detail.setScrapQuantity(2);
        detail.setManuallyAdjusted(true);
        when(workOrderMapper.selectOne(any())).thenReturn(order);
        when(nonconformityMapper.selectList(any())).thenReturn(List.of(pending));
        when(nonconformityDetailMapper.selectList(any())).thenReturn(List.of(detail));
        var summary = new FinishedTestDeviceSummaryService.Summary(LocalDate.of(2026, 11, 3),
            "WO-1", "42379", "42379", 10, 7, 3, 70);

        service().syncDeviceDefects(List.of(summary));

        assertThat(detail.getScrapQuantity()).isEqualTo(2);
        verify(nonconformityDetailMapper, never()).updateById(detail);
    }

    @Test
    void inspectorCanManuallyCreateNcrForOwnFailedRecord() {
        TenantContext.set("customer-a", "tester.a");
        InspectionRecord record = new InspectionRecord();
        record.setId("record-1");
        record.setTenantCode("customer-a");
        record.setTaskId("task-1");
        record.setVerdict("FAIL");
        InspectionTask task = new InspectionTask();
        task.setId("task-1");
        task.setTenantCode("customer-a");
        task.setProcessCode("FQC");
        task.setWorkOrderId("work-order-1");
        task.setBatchId("batch-1");
        WorkOrder workOrder = new WorkOrder();
        workOrder.setWorkOrderNo("WO-001");
        ProductionBatch batch = new ProductionBatch();
        batch.setBatchNo("BATCH-001");
        when(inspectionRecordMapper.selectById("record-1")).thenReturn(record);
        when(inspectionTaskMapper.selectById("task-1")).thenReturn(task);
        when(nonconformityMapper.selectOne(any())).thenReturn(null);
        when(nonconformityMapper.selectList(any())).thenReturn(List.of());
        when(workOrderMapper.selectById("work-order-1")).thenReturn(workOrder);
        when(productionBatchMapper.selectById("batch-1")).thenReturn(batch);
        NonconformityApplicationService service = new NonconformityApplicationService(
            nonconformityMapper, capaMapper, inspectionRecordMapper, inspectionTaskMapper, inspectionAccessScopeService,
            workOrderMapper, productionBatchMapper, nonconformityDetailMapper, administrationAuditLogMapper);

        var response = service.createNonconformity(new CreateNonconformityRequest("record-1"));

        assertThat(response.ncrNo()).matches("NCR-\\d{8}-0001");
        assertThat(response.workOrderNo()).isEqualTo("WO-001");
        assertThat(response.batchNo()).isEqualTo("BATCH-001");
        assertThat(response.status()).isEqualTo("OPEN");
        ArgumentCaptor<Nonconformity> ncrCaptor = ArgumentCaptor.forClass(Nonconformity.class);
        verify(nonconformityMapper).insert(ncrCaptor.capture());
        assertThat(ncrCaptor.getValue().getInspectionRecordId()).isEqualTo("record-1");
        assertThat(ncrCaptor.getValue().getInitiatedBy()).isEqualTo("tester.a");
        verify(inspectionAccessScopeService).requireProcessAccess("FQC");
    }

    @Test
    void inspectorOnlySeesNonconformitiesFromAssignedProcesses() {
        TenantContext.set("customer-a", "tester.a");
        Nonconformity visible = nonconformity("ncr-1", "record-fqc");
        Nonconformity hidden = nonconformity("ncr-2", "record-mask");
        InspectionRecord fqcRecord = record("record-fqc", "task-fqc");
        InspectionRecord maskRecord = record("record-mask", "task-mask");
        InspectionTask fqcTask = task("task-fqc", "FQC");
        InspectionTask maskTask = task("task-mask", "SOLDER_MASK");
        when(inspectionAccessScopeService.currentAccess()).thenReturn(
            new InspectionAccessScopeService.InspectionAccess("tester.a", "INSPECTOR", false, Set.of("FQC")));
        when(nonconformityMapper.selectList(any())).thenReturn(List.of(visible, hidden));
        when(inspectionRecordMapper.selectList(any())).thenReturn(List.of(fqcRecord, maskRecord));
        when(inspectionTaskMapper.selectList(any())).thenReturn(List.of(fqcTask, maskTask));
        when(nonconformityDetailMapper.selectList(any())).thenReturn(List.of());
        NonconformityApplicationService service = service();

        var result = service.listNonconformities(null);

        assertThat(result).extracting(item -> item.id()).containsExactly("ncr-1");
        verify(inspectionRecordMapper, times(1)).selectList(any());
        verify(inspectionTaskMapper, times(1)).selectList(any());
        verify(inspectionRecordMapper, never()).selectById(any());
        verify(inspectionTaskMapper, never()).selectById(any());
    }

    @Test
    void onlySupervisorOrAdministratorCanCloseCapa() {
        TenantContext.set("customer-a", "tester.a");
        doThrow(new org.springframework.security.access.AccessDeniedException("not supervisor"))
            .when(inspectionAccessScopeService).requireSupervisorOrAdministrator();
        NonconformityApplicationService service = service();

        assertThatThrownBy(() -> service.closeCapa("capa-1", new CloseCapaRequest("验证通过", null)))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        verifyNoInteractions(capaMapper);
    }

    @Test
    void createsManualNonconformityWithCalculatedScrapArea() {
        TenantContext.set("customer-a", "tester.a");
        WorkOrder workOrder = new WorkOrder();
        workOrder.setId("work-order-1");
        workOrder.setTenantCode("customer-a");
        workOrder.setWorkOrderNo("WO-001");
        workOrder.setInternalProductNo("INNER-001");
        workOrder.setLayerCount(4);
        workOrder.setSinglePcsArea(new BigDecimal("0.25"));
        when(workOrderMapper.selectOne(any())).thenReturn(workOrder);
        when(nonconformityMapper.selectList(any())).thenReturn(List.of());
        var request = new CreateManualNonconformityRequest(LocalDate.of(2026, 10, 20), "白班", "FQC", "成品测试",
            "品质部", "手工登记", "SCRAP", "BATCH-001", List.of(
                new CreateNonconformityDetailRequest("WO-001", "PCS", 4, "板边破损", "复核后报废",
                    null, null, null, null, null)));

        var response = service().createManualNonconformity(request);

        assertThat(response.ncrNo()).matches("NCR-\\d{8}-0001");
        ArgumentCaptor<Nonconformity> ncr = ArgumentCaptor.forClass(Nonconformity.class);
        verify(nonconformityMapper).insert(ncr.capture());
        assertThat(ncr.getValue().getInspectionRecordId()).isNull();
        assertThat(ncr.getValue().getDispositionMethod()).isEqualTo("SCRAP");
        assertThat(response.details()).hasSize(1);
        assertThat(response.details().getFirst().layerCount()).isEqualTo(4);
        assertThat(response.details().getFirst().scrapArea()).isEqualByComparingTo("1.00");
        assertThat(response.details().getFirst().manuallyAdjusted()).isTrue();
        verify(inspectionAccessScopeService).requireProcessAccess("FQC");
        verify(nonconformityDetailMapper).insert(any(NonconformityDetail.class));
    }

    @Test
    void createsManualScrapFromEnteredFactoryNumberWithoutWorkOrder() {
        TenantContext.set("customer-a", "tester.a");
        when(nonconformityMapper.selectList(any())).thenReturn(List.of());
        var request = new CreateManualNonconformityRequest(LocalDate.of(2026, 11, 3), "", "FQC", "成品测试",
            "阻焊", null, "SCRAP", null, List.of(
                new CreateNonconformityDetailRequest(null, "PCS", 8, "擦花", "", "12893", "12893a", 2,
                    new BigDecimal("0.00897"), null)));

        var response = service().createManualNonconformity(request);

        assertThat(response.workOrderNo()).isNull();
        assertThat(response.details().getFirst().internalProductNo()).isEqualTo("12893");
        assertThat(response.details().getFirst().materialNo()).isEqualTo("12893a");
        assertThat(response.details().getFirst().scrapArea()).isEqualByComparingTo("0.0717");
        verify(workOrderMapper, never()).selectOne(any());
    }

    @Test
    void importsUnmatchedExcelRowWithoutLosingTheOriginalScrapValues() {
        TenantContext.set("customer-a", "admin");
        when(nonconformityMapper.selectList(any())).thenReturn(List.of());
        var row = new ScrapExcelImportParser.ScrapRow(2, LocalDate.of(2026, 10, 14), 4, "31281", 55,
            new BigDecimal("0.02907"), "锣坏机器故障", "成型", new BigDecimal("1.59885"), "来料", "备注");

        boolean inserted = service().createImportedScrapRow("document-1", "importer", row, null);

        assertThat(inserted).isTrue();
        ArgumentCaptor<Nonconformity> ncr = ArgumentCaptor.forClass(Nonconformity.class);
        ArgumentCaptor<NonconformityDetail> detail = ArgumentCaptor.forClass(NonconformityDetail.class);
        verify(nonconformityMapper).insert(ncr.capture());
        verify(nonconformityDetailMapper).insert(detail.capture());
        assertThat(ncr.getValue().getSourceType()).isEqualTo("EXCEL");
        assertThat(ncr.getValue().getNcrNo()).matches("NCR-\\d{8}-\\d{4}");
        assertThat(ncr.getValue().getWorkOrderId()).isNull();
        assertThat(ncr.getValue().getSourceGroupKey()).isEqualTo("scrap:document-1:2");
        assertThat(detail.getValue().getInternalProductNo()).isEqualTo("31281");
        assertThat(detail.getValue().getLayerCount()).isEqualTo(4);
        assertThat(detail.getValue().getSinglePcsArea()).isEqualByComparingTo("0.02907");
        assertThat(detail.getValue().getScrapArea()).isEqualByComparingTo("1.5989");
    }

    @Test
    void importsRowsWithTheSameDocumentNumberAsOneNcrWithTwoDetails() {
        TenantContext.set("customer-b", "admin");
        var first = new ScrapExcelImportParser.ScrapRow(2, LocalDate.of(2026, 12, 10), 4,
            "31281", 55, new BigDecimal("0.02907012"), "钻偏", "钻孔",
            new BigDecimal("1.598856"), "钻孔", "第一行", "SCRAP-001");
        var second = new ScrapExcelImportParser.ScrapRow(3, LocalDate.of(2026, 12, 10), 4,
            "31282", 2, new BigDecimal("0.01234567"), "断线", "钻孔",
            new BigDecimal("0.024691"), "测试", "第二行", "SCRAP-001");

        boolean inserted = service().createImportedScrapRows("document-1", "importer",
            List.of(first, second), java.util.Arrays.asList(null, null));

        assertThat(inserted).isTrue();
        ArgumentCaptor<Nonconformity> ncr = ArgumentCaptor.forClass(Nonconformity.class);
        ArgumentCaptor<NonconformityDetail> details = ArgumentCaptor.forClass(NonconformityDetail.class);
        verify(nonconformityMapper).insert(ncr.capture());
        verify(nonconformityDetailMapper, org.mockito.Mockito.times(2)).insert(details.capture());
        assertThat(ncr.getValue().getNcrNo()).isEqualTo("SCRAP-001");
        assertThat(ncr.getValue().getSourceGroupKey()).isEqualTo("scrap:document-1:document:SCRAP-001");
        assertThat(details.getAllValues()).extracting(NonconformityDetail::getLineNo).containsExactly(1, 2);
        assertThat(details.getAllValues()).extracting(NonconformityDetail::getScrapArea)
            .containsExactly(new BigDecimal("1.5989"), new BigDecimal("0.0247"));
    }

    @Test
    void listsImportedScrapWithLinkedFactoryNumberWithoutChangingOriginalExcelCode() {
        TenantContext.set("customer-a", "admin");
        Nonconformity ncr = nonconformity("ncr-1", null);
        ncr.setSourceType("EXCEL");
        ncr.setWorkOrderId("order-1");
        NonconformityDetail detail = new NonconformityDetail();
        detail.setNonconformityId("ncr-1");
        detail.setWorkOrderId("order-1");
        detail.setInternalProductNo("43605");
        WorkOrder order = new WorkOrder();
        order.setId("order-1");
        order.setInternalProductNo("02PT43605A01");
        order.setMaterialNo("FR-4");
        order.setCustomerOrderNo("PI-1");
        order.setSinglePcsArea(new BigDecimal("0.01038000"));
        when(inspectionAccessScopeService.currentAccess()).thenReturn(
            new InspectionAccessScopeService.InspectionAccess("admin", "TENANT_ADMIN", true, Set.of()));
        when(nonconformityMapper.selectList(any())).thenReturn(List.of(ncr));
        when(nonconformityDetailMapper.selectList(any())).thenReturn(List.of(detail));
        when(workOrderMapper.selectList(any())).thenReturn(List.of(order));

        var line = service().listNonconformities(null).getFirst().details().getFirst();

        assertThat(line.internalProductNo()).isEqualTo("43605");
        assertThat(line.customerOrderNo()).isEqualTo("PI-1");
        assertThat(line.singlePcsArea()).isEqualByComparingTo("0.01038000");
        assertThat(new ObjectMapper().valueToTree(line).path("workOrderInternalProductNo").asText())
            .isEqualTo("02PT43605A01");
        verify(workOrderMapper).selectList(org.mockito.ArgumentMatchers.argThat(wrapper ->
            wrapper instanceof com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<?> query
                && query.getSqlSelect().contains("customer_order_no")
                && query.getSqlSelect().contains("single_pcs_area")));
    }

    @Test
    void listsNonconformitiesWithBatchedDetailsAndOrders() {
        TenantContext.set("customer-a", "admin");
        Nonconformity first = nonconformity("ncr-1", null);
        first.setWorkOrderId("order-1");
        first.setBatchId("batch-1");
        Nonconformity second = nonconformity("ncr-2", null);
        second.setWorkOrderId("order-1");
        NonconformityDetail firstLine = new NonconformityDetail();
        firstLine.setNonconformityId("ncr-1");
        firstLine.setWorkOrderId("order-1");
        firstLine.setLineNo(1);
        NonconformityDetail secondLine = new NonconformityDetail();
        secondLine.setNonconformityId("ncr-2");
        secondLine.setWorkOrderId("order-1");
        secondLine.setLineNo(1);
        WorkOrder order = new WorkOrder();
        order.setId("order-1");
        order.setWorkOrderNo("WO-1");
        ProductionBatch batch = new ProductionBatch();
        batch.setId("batch-1");
        batch.setBatchNo("BATCH-1");
        when(inspectionAccessScopeService.currentAccess()).thenReturn(
            new InspectionAccessScopeService.InspectionAccess("admin", "TENANT_ADMIN", true, Set.of()));
        when(nonconformityMapper.selectList(any())).thenReturn(List.of(first, second));
        when(nonconformityDetailMapper.selectList(any())).thenReturn(List.of(firstLine, secondLine));
        when(workOrderMapper.selectList(any())).thenReturn(List.of(order));
        when(productionBatchMapper.selectList(any())).thenReturn(List.of(batch));

        var result = service().listNonconformities(null);

        assertThat(result).extracting(item -> item.workOrderNo()).containsExactly("WO-1", "WO-1");
        assertThat(result.getFirst().batchNo()).isEqualTo("BATCH-1");
        assertThat(result).extracting(item -> item.details().size()).containsExactly(1, 1);
        verify(nonconformityDetailMapper, times(1)).selectList(any());
        verify(workOrderMapper, times(1)).selectList(any());
        verify(workOrderMapper, never()).selectById(any());
    }

    @Test
    void rejectsImportedRowBindingToAnOrderEnteredAfterExcelDate() {
        TenantContext.set("customer-a", "admin");
        Nonconformity ncr = nonconformity("ncr-1", null);
        ncr.setSourceType("EXCEL");
        ncr.setStatus("OPEN");
        ncr.setDetectionDate(LocalDate.of(2026, 10, 14));
        ncr.setProcessCode("FQC");
        NonconformityDetail detail = new NonconformityDetail();
        detail.setId("detail-1");
        detail.setTenantCode("customer-a");
        detail.setNonconformityId("ncr-1");
        detail.setInternalProductNo("31281");
        WorkOrder order = new WorkOrder();
        order.setTenantCode("customer-a");
        order.setInternalProductNo("02PT31281A01");
        order.setInputDate(LocalDate.of(2026, 10, 15));
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        when(nonconformityDetailMapper.selectById("detail-1")).thenReturn(detail);
        when(workOrderMapper.selectOne(any())).thenReturn(order);

        assertThatThrownBy(() -> service().bindImportedScrapRow("ncr-1", "detail-1", "WO-LATE"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("晚于");
        verify(nonconformityDetailMapper, never()).updateById(any(NonconformityDetail.class));
    }

    @Test
    void manualNonconformityCanStartCapaUsingItsProcessAccess() {
        TenantContext.set("customer-a", "tester.a");
        Nonconformity ncr = nonconformity("ncr-1", null);
        ncr.setProcessCode("FQC");
        when(nonconformityMapper.selectById("ncr-1")).thenReturn(ncr);
        when(capaMapper.selectOne(any())).thenReturn(null);
        when(capaMapper.selectCount(any())).thenReturn(0L);

        service().createCapa("ncr-1", new CreateCapaRequest("板边破损", null, null, null, null, null));

        verify(inspectionAccessScopeService).requireProcessAccess("FQC");
        verifyNoInteractions(inspectionRecordMapper);
    }

    private NonconformityApplicationService service() {
        return new NonconformityApplicationService(nonconformityMapper, capaMapper, inspectionRecordMapper,
            inspectionTaskMapper, inspectionAccessScopeService, workOrderMapper, productionBatchMapper, nonconformityDetailMapper,
            administrationAuditLogMapper);
    }

    private Nonconformity nonconformity(String id, String recordId) {
        Nonconformity ncr = new Nonconformity();
        ncr.setId(id);
        ncr.setTenantCode("customer-a");
        ncr.setNcrNo("NCR-" + id);
        ncr.setInspectionRecordId(recordId);
        return ncr;
    }

    private InspectionRecord record(String id, String taskId) {
        InspectionRecord record = new InspectionRecord();
        record.setId(id);
        record.setTenantCode("customer-a");
        record.setTaskId(taskId);
        return record;
    }

    private InspectionTask task(String id, String processCode) {
        InspectionTask task = new InspectionTask();
        task.setId(id);
        task.setTenantCode("customer-a");
        task.setProcessCode(processCode);
        return task;
    }
}
