package com.pcbqms.reporting.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pcbqms.inspection.api.NonconformityDetailResponse;
import com.pcbqms.inspection.api.NonconformityResponse;
import com.pcbqms.inspection.application.NonconformityApplicationService;
import com.pcbqms.inspection.domain.Nonconformity;
import com.pcbqms.inspection.domain.NonconformityDetail;
import com.pcbqms.workorder.domain.WorkOrder;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ScrapStatisticsExportServiceTest {
    @Mock private NonconformityApplicationService nonconformityApplicationService;

    @Test
    void exportsTheVisibleDetailColumnsAndAppliesTheCurrentFilter() throws Exception {
        NonconformityDetail detail = new NonconformityDetail();
        detail.setProcessName("AOI");
        detail.setInternalProductNo("43271");
        detail.setUnit("PCS");
        detail.setScrapQuantity(6);
        detail.setSinglePcsArea(new BigDecimal("0.02760000"));
        detail.setScrapArea(new BigDecimal("0.1656"));
        detail.setScrapReason("钻偏");
        detail.setRemark("客户确认");
        WorkOrder order = new WorkOrder();
        order.setWorkOrderNo("WO-001");
        order.setInternalProductNo("029936");
        order.setLayerCount(4);
        order.setCustomerOrderNo("PI10103423");
        NonconformityDetailResponse line = NonconformityDetailResponse.from(detail, order);
        when(nonconformityApplicationService.listNonconformities(null)).thenReturn(List.of(
            ncr("SCRAP", "APPROVED", line), ncr("REWORK", "OPEN", line), ncr("SCRAP", "CANCELLED", line)));

        byte[] content = new ScrapStatisticsExportService(nonconformityApplicationService).exportExcel(
            new ScrapStatisticsExportService.DetailFilter("SCRAP", LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 6, 30), "AOI", "钻孔", "WO-001", "PI10103423", "029936", "43271"));

        verify(nonconformityApplicationService).listNonconformities(null);
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            var sheet = workbook.getSheet("报废明细表");
            String[] headers = new String[23];
            for (int index = 0; index < headers.length; index++) headers[index] = sheet.getRow(0).getCell(index).getStringCellValue();
            assertThat(headers).containsExactly("单据编号", "检测日期", "班次", "检验工序", "责任部门", "处置方式",
                "生产指令", "订单编号", "厂内编号", "料号", "层数", "单位", "单 PCS 面积", "报废数量", "报废总面积",
                "报废原因", "明细备注", "单据备注", "创建来源", "创建日期", "状态", "审核人", "审核时间");
            var row = sheet.getRow(1);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("SCRAP-001");
            assertThat(row.getCell(1).getLocalDateTimeCellValue().toLocalDate()).isEqualTo(LocalDate.of(2026, 6, 2));
            assertThat(row.getCell(5).getStringCellValue()).isEqualTo("报废");
            assertThat(row.getCell(6).getStringCellValue()).isEqualTo("WO-001");
            assertThat(row.getCell(8).getStringCellValue()).isEqualTo("029936");
            assertThat(row.getCell(9).getStringCellValue()).isEqualTo("43271");
            assertThat(row.getCell(12).getNumericCellValue()).isEqualTo(0.0276);
            assertThat(row.getCell(13).getNumericCellValue()).isEqualTo(6);
            assertThat(row.getCell(14).getNumericCellValue()).isEqualTo(0.1656);
            assertThat(row.getCell(15).getStringCellValue()).isEqualTo("钻偏");
            assertThat(row.getCell(16).getStringCellValue()).isEqualTo("客户确认");
            assertThat(row.getCell(18).getStringCellValue()).isEqualTo("检验员");
            assertThat(row.getCell(20).getStringCellValue()).isEqualTo("已审核");
            assertThat(row.getCell(12).getCellStyle().getDataFormatString()).isEqualTo("0.00000000");
            assertThat(row.getCell(14).getCellStyle().getDataFormatString()).isEqualTo("0.0000");
            assertThat(sheet.getLastRowNum()).isEqualTo(2);
        }
    }

    @Test
    void keepsTheImportTemplateColumnsUnchanged() throws Exception {
        byte[] content = new ScrapStatisticsExportService(nonconformityApplicationService).templateExcel();
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            var row = workbook.getSheet("报废明细").getRow(0);
            assertThat(row.getLastCellNum()).isEqualTo((short) 11);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("时间");
            assertThat(row.getCell(10).getStringCellValue()).isEqualTo("单据编号");
        }
    }

    private NonconformityResponse ncr(String method, String status, NonconformityDetailResponse detail) {
        Nonconformity ncr = new Nonconformity();
        ncr.setDispositionMethod(method);
        ncr.setNcrNo(method + "-001");
        ncr.setStatus(status);
        ncr.setSourceType("EXCEL");
        ncr.setInitiatedBy("检验员");
        ncr.setCreatedAt(LocalDateTime.of(2026, 6, 2, 8, 30));
        ncr.setDetectionDate(LocalDate.of(2026, 6, 2));
        ncr.setResponsibleDepartment("钻孔");
        return NonconformityResponse.from(ncr, "WO-001", null, List.of(detail));
    }
}
