package com.pcbqms.reporting.application;

import com.pcbqms.common.tenancy.TenantContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ScrapAnalysisService {
    private final JdbcTemplate jdbcTemplate;

    public record Month(String month, Map<String, BigDecimal> scrapAreas, BigDecimal receiptArea) { }

    public List<Month> monthly() {
        String tenant = TenantContext.tenantCode();
        Map<String, Map<String, BigDecimal>> scraps = new TreeMap<>();
        jdbcTemplate.query("""
            SELECT DATE_FORMAT(ncr.detection_date, '%Y-%m') AS month_key,
                   COALESCE(NULLIF(TRIM(ncr.responsible_department), ''), '其它/市场') AS department,
                   SUM(ROUND(COALESCE(detail.scrap_area, 0), 4)) AS area
            FROM qms_nonconformity ncr
            JOIN qms_nonconformity_detail detail ON detail.nonconformity_id = ncr.id
                AND detail.tenant_code = ncr.tenant_code
            WHERE ncr.tenant_code = ? AND ncr.detection_date IS NOT NULL
              AND ncr.status <> 'CANCELLED' AND ncr.disposition_method = 'SCRAP'
            GROUP BY month_key, department
            """, rs -> {
            String month = rs.getString("month_key");
            String department = rs.getString("department");
            scraps.computeIfAbsent(month, ignored -> new LinkedHashMap<>())
                .put(department, rs.getBigDecimal("area").setScale(4, RoundingMode.HALF_UP));
        }, tenant);

        Map<String, BigDecimal> receipts = new TreeMap<>();
        jdbcTemplate.query("""
            SELECT LEFT(erp_receipt_date, 7) AS month_key,
                   SUM(CAST(REPLACE(erp_receipt_area_square_meters, ',', '') AS DECIMAL(20, 4))) AS area
            FROM qms_finished_goods_receipt
            WHERE tenant_code = ? AND status = 'ACTIVE'
              AND erp_receipt_date REGEXP '^[0-9]{4}-[0-9]{2}'
              AND erp_receipt_area_square_meters REGEXP '^[0-9,]+([.][0-9]+)?$'
            GROUP BY month_key
            """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                receipts.put(rs.getString("month_key"),
                    rs.getBigDecimal("area").setScale(4, RoundingMode.HALF_UP));
            }, tenant);

        Map<String, Month> months = new TreeMap<>();
        scraps.forEach((month, areas) -> months.put(month,
            new Month(month, areas, receipts.getOrDefault(month, BigDecimal.ZERO))));
        receipts.forEach((month, area) -> months.putIfAbsent(month,
            new Month(month, Map.of(), area)));
        List<Month> result = new ArrayList<>(months.values());
        java.util.Collections.reverse(result);
        return result;
    }
}
