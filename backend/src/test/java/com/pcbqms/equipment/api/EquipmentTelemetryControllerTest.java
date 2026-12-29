package com.pcbqms.equipment.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pcbqms.equipment.application.EquipmentTelemetryApplicationService;
import com.pcbqms.equipment.application.EquipmentTelemetryQueryApplicationService;
import com.pcbqms.equipment.application.FinishedTestDeviceSummaryService;
import com.pcbqms.integration.application.GatewayIntegrationAuthentication;
import com.pcbqms.inspection.application.FlyingProbeInspectionProjectionService;
import com.pcbqms.access.application.InspectionAccessScopeService;
import com.pcbqms.common.tenancy.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class EquipmentTelemetryControllerTest {
    @Test
    void zhongboBatchRebuildsSettlementsOnceAfterAllSuccessfulBindings() {
        TenantContext.set("customer-b", "admin");
        var summary = mock(FinishedTestDeviceSummaryService.class);
        var jdbc = mock(JdbcTemplate.class);
        for (String id : List.of("z1", "z2", "z3")) {
            when(jdbc.queryForList(any(String.class), eq(String.class), eq(id), eq("customer-b")))
                .thenReturn(List.of("ZHONGBO_TEST_REPORT"));
        }
        var controller = new EquipmentTelemetryController(mock(GatewayIntegrationAuthentication.class),
            mock(EquipmentTelemetryApplicationService.class), mock(EquipmentTelemetryQueryApplicationService.class),
            summary, mock(FlyingProbeInspectionProjectionService.class), mock(InspectionAccessScopeService.class), jdbc);

        var result = controller.batchWorkOrder(new EquipmentTelemetryController.BatchWorkOrderRequest(
            List.of("z1", "z2", "z3"), "BIND", "26120471")).data();

        assertThat(result.changed()).isEqualTo(3);
        assertThat(result.skipped()).isZero();
        for (String id : List.of("z1", "z2", "z3")) {
            verify(summary).bindZhongboWorkOrder(id, "26120471", false);
        }
        verify(summary).settleIdleMaterials(any(java.time.LocalDateTime.class));
    }

    @AfterEach
    void clearTenant() { TenantContext.clear(); }

    @Test
    void batchCancellationReportsEachSkippedRecord() {
        TenantContext.set("tenant-a", "supervisor");
        var summary = mock(FinishedTestDeviceSummaryService.class);
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(any(String.class), eq(String.class), eq("z1"), eq("tenant-a")))
            .thenReturn(List.of("ZHONGBO_TEST_REPORT"));
        doThrow(new IllegalArgumentException("已有处置单")).when(summary).unbindZhongboWorkOrder("z1");
        var controller = new EquipmentTelemetryController(mock(GatewayIntegrationAuthentication.class),
            mock(EquipmentTelemetryApplicationService.class), mock(EquipmentTelemetryQueryApplicationService.class),
            summary, mock(FlyingProbeInspectionProjectionService.class), mock(InspectionAccessScopeService.class), jdbc);

        var result = controller.batchWorkOrder(new EquipmentTelemetryController.BatchWorkOrderRequest(
            List.of("z1"), "CANCEL", null)).data();

        assertThat(result.changed()).isZero();
        assertThat(result.skipped()).isEqualTo(1);
        assertThat(result.reasons()).containsExactly("z1：已有处置单");
    }

    @Test
    void returnsDeviceDimensionForFinishedTestSummary() throws Exception {
        var summary = mock(FinishedTestDeviceSummaryService.class);
        when(summary.listDeviceSummary()).thenReturn(List.of(new FinishedTestDeviceSummaryService.DeviceSummary(
            java.time.LocalDate.of(2026, 11, 10), "WTD-1", "WO-1", "ORDER-1", "IN-1", "PCB-1", 4, 3, 1, 75)));
        var controller = new EquipmentTelemetryController(
            mock(GatewayIntegrationAuthentication.class), mock(EquipmentTelemetryApplicationService.class),
            mock(EquipmentTelemetryQueryApplicationService.class), summary,
            mock(FlyingProbeInspectionProjectionService.class), mock(InspectionAccessScopeService.class), mock(JdbcTemplate.class));

        MockMvcBuilders.standaloneSetup(controller).build()
            .perform(get("/api/v1/equipment/telemetry/finished-test-summary/by-device"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].equipmentCode").value("WTD-1"))
            .andExpect(jsonPath("$.data[0].customerOrderNo").value("ORDER-1"))
            .andExpect(jsonPath("$.data[0].totalCount").value(4));
    }

    @Test
    void returnsTodayBadBoardsByMaterial() throws Exception {
        var summary = mock(FinishedTestDeviceSummaryService.class);
        when(summary.todayBadBoards()).thenReturn(new FinishedTestDeviceSummaryService.DailyMaterialBadBoards(
            "2026-11-10", List.of(new FinishedTestDeviceSummaryService.MaterialBadCount("42713", 24))));
        var controller = new EquipmentTelemetryController(
            mock(GatewayIntegrationAuthentication.class), mock(EquipmentTelemetryApplicationService.class),
            mock(EquipmentTelemetryQueryApplicationService.class), summary,
            mock(FlyingProbeInspectionProjectionService.class), mock(InspectionAccessScopeService.class), mock(JdbcTemplate.class));

        MockMvcBuilders.standaloneSetup(controller).build()
            .perform(get("/api/v1/equipment/telemetry/today-bad-boards-by-material"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.date").value("2026-11-10"))
            .andExpect(jsonPath("$.data.materials[0].materialNo").value("42713"))
            .andExpect(jsonPath("$.data.materials[0].badCount").value(24));
    }

    @Test
    void acceptsAllDocumentedZhongboFields() throws Exception {
        var service = mock(EquipmentTelemetryApplicationService.class);
        when(service.receive(any())).thenReturn(new EquipmentTelemetryResponse(1, 0));
        var controller = new EquipmentTelemetryController(
            mock(GatewayIntegrationAuthentication.class), service, mock(EquipmentTelemetryQueryApplicationService.class),
            mock(FinishedTestDeviceSummaryService.class), mock(FlyingProbeInspectionProjectionService.class),
            mock(InspectionAccessScopeService.class), mock(JdbcTemplate.class)
        );
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();

        mvc.perform(post("/api/v1/equipment/telemetry")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"events":[{"username":"probe-user","machineName":"0002","deviceTime":"2026-11-05T15:37:56",
                    "eventType":"ZHONGBO_TEST_REPORT","status":"PROCESSING","recordNo":"ZB-1","machiningCount":1,
                    "materialNo":"19250","workOrderNo":"WO-1","batchNo":"B-1","alarmCode":"E-1","alarmMessage":"detail",
                    "attributes":{"PortNumber":"19250","PanelsTested":1,"ErrorTested":0,"OpenErrors":0,
                    "ShortErrors":0,"totalPoints":22000,"utilizationRate":8.64,"utilizationDuration":285,
                    "Counts":1,"openThresh":20.0,"shortThresh":30000000.0,"hit":4744,"vendorStatus":"Run"}}]}
                    """))
            .andExpect(status().isOk());

        var captured = ArgumentCaptor.forClass(EquipmentTelemetryRequest.class);
        verify(service).receive(captured.capture());
        var event = captured.getValue().events().getFirst();
        assertThat(event.machineName()).isEqualTo("0002");
        assertThat(event.username()).isEqualTo("probe-user");
        assertThat(event.deviceTime().toString()).isEqualTo("2026-11-05T15:37:56");
        assertThat(event.eventType()).isEqualTo("ZHONGBO_TEST_REPORT");
        assertThat(event.status()).isEqualTo("PROCESSING");
        assertThat(event.recordNo()).isEqualTo("ZB-1");
        assertThat(event.machiningCount()).isEqualTo(1);
        assertThat(event.materialNo()).isEqualTo("19250");
        assertThat(event.workOrderNo()).isEqualTo("WO-1");
        assertThat(event.batchNo()).isEqualTo("B-1");
        assertThat(event.alarmCode()).isEqualTo("E-1");
        assertThat(event.alarmMessage()).isEqualTo("detail");
        assertThat(event.attributes()).containsKeys("PortNumber", "PanelsTested", "ErrorTested", "OpenErrors",
            "ShortErrors", "totalPoints", "utilizationRate", "utilizationDuration", "Counts", "openThresh",
            "shortThresh", "hit", "vendorStatus");
    }

    @Test
    void forwardsHistoryEventTypeAndSearchFilters() throws Exception {
        var queryService = mock(EquipmentTelemetryQueryApplicationService.class);
        when(queryService.pageHistory(any())).thenReturn(new EquipmentTelemetryHistoryPageResponse(List.of(), null, 100));
        var controller = new EquipmentTelemetryController(
            mock(GatewayIntegrationAuthentication.class), mock(EquipmentTelemetryApplicationService.class), queryService,
            mock(FinishedTestDeviceSummaryService.class), mock(FlyingProbeInspectionProjectionService.class),
            mock(InspectionAccessScopeService.class), mock(JdbcTemplate.class)
        );
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();

        mvc.perform(get("/api/v1/equipment/telemetry/history")
                .param("eventType", "FLYING_PROBE_TEST_COUNTERS")
                .param("page", "3")
                .param("limit", "10")
                .param("includeTotal", "false")
                .param("sortOrder", "asc")
                .param("keyword", "42946")
                .param("workOrderNo", "WO-1")
                .param("customerOrderNo", "ORDER-1")
                .param("internalProductNo", "02PT42777A01"))
            .andExpect(status().isOk());

        var query = ArgumentCaptor.forClass(EquipmentTelemetryHistoryQuery.class);
        verify(queryService).pageHistory(query.capture());
        var json = new ObjectMapper().findAndRegisterModules().valueToTree(query.getValue());
        assertThat(json.path("eventType").asText()).isEqualTo("FLYING_PROBE_TEST_COUNTERS");
        assertThat(json.path("page").asInt()).isEqualTo(3);
        assertThat(json.path("limit").asInt()).isEqualTo(10);
        assertThat(json.path("includeTotal").asBoolean()).isFalse();
        assertThat(json.path("sortOrder").asText()).isEqualTo("asc");
        assertThat(json.path("keyword").asText()).isEqualTo("42946");
        assertThat(json.path("workOrderNo").asText()).isEqualTo("WO-1");
        assertThat(json.path("customerOrderNo").asText()).isEqualTo("ORDER-1");
        assertThat(json.path("internalProductNo").asText()).isEqualTo("02PT42777A01");
    }
}
