package com.pcbqms.reporting.application;

import com.pcbqms.inspection.api.NonconformityDetailResponse;
import com.pcbqms.inspection.api.NonconformityResponse;
import com.pcbqms.inspection.application.NonconformityApplicationService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class ScrapStatisticsExportService {
    private static final String[] IMPORT_HEADERS = {"时间", "层数", "厂内型号", "数量", "单pcs面积", "主要问题",
        "责任部门", "报废总面积", "报废工站", "备注", "单据编号"};
    private static final String[] DETAIL_HEADERS = {"单据编号", "检测日期", "班次", "检验工序", "责任部门", "处置方式",
        "生产指令", "订单编号", "厂内编号", "料号", "层数", "单位", "单 PCS 面积", "报废数量", "报废总面积",
        "报废原因", "明细备注", "单据备注", "创建来源", "创建日期", "状态", "审核人", "审核时间"};

    private final NonconformityApplicationService nonconformityApplicationService;

    public record DetailFilter(String ncrNo, LocalDate from, LocalDate to, String process, String department,
                               String workOrderNo, String customerOrderNo, String internalNo, String materialNo) { }

    public byte[] templateExcel() {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Row header = workbook.createSheet("报废明细").createRow(0);
            for (int index = 0; index < IMPORT_HEADERS.length; index++) {
                header.createCell(index).setCellValue(IMPORT_HEADERS[index]);
            }
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("报废明细模板生成失败", exception);
        }
    }

    public byte[] exportExcel(DetailFilter filter) {
        var nonconformities = nonconformityApplicationService.listNonconformities(null);
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("报废明细表");
            CellStyle body = workbook.createCellStyle();
            body.setBorderBottom(BorderStyle.THIN);
            body.setBorderTop(BorderStyle.THIN);
            body.setBorderLeft(BorderStyle.THIN);
            body.setBorderRight(BorderStyle.THIN);
            CellStyle header = workbook.createCellStyle();
            header.cloneStyleFrom(body);
            header.setFillForegroundColor(IndexedColors.PALE_BLUE.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            Font font = workbook.createFont();
            font.setBold(true);
            header.setFont(font);
            CellStyle date = dateStyle(workbook, body, "yyyy-mm-dd");
            CellStyle dateTime = dateStyle(workbook, body, "yyyy-mm-dd hh:mm:ss");
            CellStyle unitArea = dateStyle(workbook, body, "0.00000000");
            CellStyle scrapArea = dateStyle(workbook, body, "0.0000");

            Row headings = sheet.createRow(0);
            for (int index = 0; index < DETAIL_HEADERS.length; index++) {
                headings.createCell(index).setCellValue(DETAIL_HEADERS[index]);
                headings.getCell(index).setCellStyle(header);
                sheet.setColumnWidth(index, (index == 12 || index == 19 || index == 22 ? 22 : 17) * 256);
            }
            int rowIndex = 1;
            for (NonconformityResponse ncr : nonconformities) {
                for (NonconformityDetailResponse detail : ncr.details()) {
                    if (!matches(filter, ncr, detail)) continue;
                    Row row = sheet.createRow(rowIndex++);
                    for (int index = 0; index < DETAIL_HEADERS.length; index++) row.createCell(index).setCellStyle(body);
                    text(row, 0, ncr.ncrNo());
                    date(row, 1, ncr.detectionDate(), date);
                    text(row, 2, ncr.shiftName());
                    text(row, 3, ncr.processName());
                    text(row, 4, ncr.responsibleDepartment());
                    text(row, 5, disposition(ncr.dispositionMethod()));
                    text(row, 6, StringUtils.hasText(detail.workOrderNo()) ? detail.workOrderNo() : "待关联");
                    text(row, 7, detail.customerOrderNo());
                    text(row, 8, factoryNo(ncr, detail));
                    text(row, 9, materialNo(ncr, detail));
                    number(row, 10, detail.layerCount(), null);
                    text(row, 11, detail.unit());
                    number(row, 12, detail.singlePcsArea(), unitArea);
                    number(row, 13, detail.scrapQuantity(), null);
                    number(row, 14, detail.scrapArea(), scrapArea);
                    text(row, 15, detail.scrapReason());
                    text(row, 16, detail.remark());
                    text(row, 17, ncr.remark());
                    text(row, 18, "DEVICE".equals(ncr.sourceType()) ? "系统自动生成" : ncr.initiatedBy());
                    dateTime(row, 19, ncr.createdAt(), dateTime);
                    text(row, 20, status(ncr.status()));
                    text(row, 21, ncr.reviewedBy());
                    dateTime(row, 22, ncr.reviewedAt(), dateTime);
                }
            }
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new CellRangeAddress(0, Math.max(0, rowIndex - 1), 0, DETAIL_HEADERS.length - 1));
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("报废明细 Excel 生成失败", exception);
        }
    }

    private CellStyle dateStyle(Workbook workbook, CellStyle body, String format) {
        CellStyle style = workbook.createCellStyle();
        style.cloneStyleFrom(body);
        style.setDataFormat(workbook.createDataFormat().getFormat(format));
        return style;
    }

    private boolean matches(DetailFilter filter, NonconformityResponse ncr, NonconformityDetailResponse detail) {
        return containsIgnoreCase(ncr.ncrNo(), filter.ncrNo())
            && (filter.from() == null || ncr.detectionDate() != null && !ncr.detectionDate().isBefore(filter.from()))
            && (filter.to() == null || ncr.detectionDate() != null && !ncr.detectionDate().isAfter(filter.to()))
            && (!StringUtils.hasText(filter.process()) || contains(ncr.processName(), filter.process())
                || contains(detail.processName(), filter.process()))
            && contains(ncr.responsibleDepartment(), filter.department())
            && contains(detail.workOrderNo(), filter.workOrderNo())
            && containsIgnoreCase(detail.customerOrderNo(), filter.customerOrderNo())
            && containsIgnoreCase(factoryNo(ncr, detail), filter.internalNo())
            && containsIgnoreCase(materialNo(ncr, detail), filter.materialNo());
    }

    private boolean contains(String value, String filter) {
        return !StringUtils.hasText(filter) || value != null && value.contains(filter);
    }

    private boolean containsIgnoreCase(String value, String filter) {
        return !StringUtils.hasText(filter) || value != null
            && value.toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT));
    }

    private String factoryNo(NonconformityResponse ncr, NonconformityDetailResponse detail) {
        return "EXCEL".equals(ncr.sourceType()) ? detail.workOrderInternalProductNo() : detail.internalProductNo();
    }

    private String materialNo(NonconformityResponse ncr, NonconformityDetailResponse detail) {
        return "EXCEL".equals(ncr.sourceType()) && detail.internalProductNo() != null
            && detail.internalProductNo().matches("\\d{5}") ? detail.internalProductNo() : detail.materialNo();
    }

    private String disposition(String value) {
        return switch (value == null ? "" : value) {
            case "SCRAP" -> "报废";
            case "REWORK" -> "返工";
            case "CONCESSION" -> "让步接收";
            default -> value;
        };
    }

    private String status(String value) {
        return switch (value == null ? "" : value) {
            case "OPEN" -> "待处置";
            case "PENDING_REVIEW" -> "待审核";
            case "APPROVED" -> "已审核";
            case "CAPA_OPEN" -> "CAPA 处理中";
            case "CLOSED" -> "已关闭";
            case "CANCELLED", "CANCELED" -> "已取消";
            default -> value;
        };
    }

    private void text(Row row, int column, String value) {
        row.getCell(column).setCellValue(StringUtils.hasText(value) ? value : "—");
    }

    private void number(Row row, int column, Number value, CellStyle style) {
        if (value != null) row.getCell(column).setCellValue(value.doubleValue());
        if (style != null) row.getCell(column).setCellStyle(style);
    }

    private void date(Row row, int column, LocalDate value, CellStyle style) {
        if (value != null) row.getCell(column).setCellValue(value.atStartOfDay());
        row.getCell(column).setCellStyle(style);
    }

    private void dateTime(Row row, int column, LocalDateTime value, CellStyle style) {
        if (value != null) row.getCell(column).setCellValue(value);
        row.getCell(column).setCellStyle(style);
    }
}
