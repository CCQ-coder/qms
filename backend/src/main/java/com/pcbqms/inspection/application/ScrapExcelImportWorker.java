package com.pcbqms.inspection.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pcbqms.common.tenancy.TenantContext;
import com.pcbqms.integration.domain.SourceDocument;
import com.pcbqms.integration.infrastructure.persistence.SourceDocumentMapper;
import com.pcbqms.integration.infrastructure.storage.LocalAttachmentStorage;
import com.pcbqms.workorder.domain.WorkOrder;
import com.pcbqms.workorder.infrastructure.persistence.WorkOrderMapper;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ScrapExcelImportWorker {
    private final JdbcTemplate jdbcTemplate;
    private final SourceDocumentMapper documentMapper;
    private final LocalAttachmentStorage storage;
    private final ScrapExcelImportParser parser;
    private final WorkOrderMapper workOrderMapper;
    private final NonconformityApplicationService nonconformityService;
    private final ObjectMapper objectMapper;

    @Scheduled(fixedDelayString = "${qms.scrap-import.fixed-delay-ms:3000}")
    public synchronized void run() {
        for (String tenant : jdbcTemplate.queryForList(
            "SELECT code FROM qms_tenant WHERE status = 'ACTIVE' ORDER BY code", String.class)) {
            TenantContext.set(tenant, "admin");
            try {
                List<SourceDocument> jobs = documentMapper.selectList(Wrappers.lambdaQuery(SourceDocument.class)
                    .eq(SourceDocument::getTenantCode, tenant)
                    .eq(SourceDocument::getDocumentType, ScrapExcelImportService.DOCUMENT_TYPE)
                    .in(SourceDocument::getStatus, "PENDING", "PROCESSING")
                    .orderByAsc(SourceDocument::getCreatedAt).last("LIMIT 5"));
                for (SourceDocument document : jobs) {
                    if ("PROCESSING".equals(document.getStatus()) && document.getProcessingUpdatedAt() != null
                        && document.getProcessingUpdatedAt().isAfter(LocalDateTime.now().minusMinutes(5))) continue;
                    process(document);
                }
            } finally {
                TenantContext.clear();
            }
        }
    }

    private void process(SourceDocument document) {
        List<String> errors = new ArrayList<>();
        try {
            saveProgress(document, "PROCESSING", ScrapImportProgress.empty());
            var parsed = parser.parse(Files.readAllBytes(storage.resolve(document.getStoragePath())));
            errors.addAll(parsed.errors().stream().limit(100).toList());
            List<WorkOrder> orders = workOrderMapper.selectList(Wrappers.lambdaQuery(WorkOrder.class)
                .eq(WorkOrder::getTenantCode, document.getTenantCode()));
            int imported = 0;
            int unmatched = 0;
            int invalid = parsed.errors().size();
            int total = parsed.rows().size() + invalid;
            Map<String, List<ScrapExcelImportParser.ScrapRow>> groups = new LinkedHashMap<>();
            for (var row : parsed.rows()) {
                String key = row.documentNo() == null ? "row:" + row.rowNumber() : "document:" + row.documentNo();
                groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row);
            }
            for (var group : groups.values()) {
                try {
                    List<WorkOrder> matched = group.stream().map(row ->
                        ScrapWorkOrderMatcher.closest(row.internalProductNo(), row.date(), orders).orElse(null)).toList();
                    nonconformityService.createImportedScrapRows(document.getId(), document.getCreatedBy(), group, matched);
                    imported += group.size();
                    unmatched += (int) matched.stream().filter(java.util.Objects::isNull).count();
                } catch (RuntimeException exception) {
                    invalid += group.size();
                    if (errors.size() < 100) errors.add("第 " + group.getFirst().rowNumber() + " 行起："
                        + (exception instanceof IllegalArgumentException ? exception.getMessage() : "写入失败"));
                    log.warn("报废明细单据导入失败，任务={}，行={}", document.getId(), group.getFirst().rowNumber(), exception);
                }
                saveProgress(document, "PROCESSING", new ScrapImportProgress(total, imported + invalid,
                    imported, unmatched, invalid, List.copyOf(errors)));
            }
            saveProgress(document, "COMPLETED", new ScrapImportProgress(total, total, imported, unmatched,
                invalid, List.copyOf(errors)));
        } catch (Exception exception) {
            log.warn("报废明细导入任务失败，任务={}", document.getId(), exception);
            errors.add(exception instanceof IllegalArgumentException ? exception.getMessage() : "导入失败，请查看服务日志");
            saveProgress(document, "FAILED", new ScrapImportProgress(0, 0, 0, 0, 0, List.copyOf(errors)));
        }
    }

    private void saveProgress(SourceDocument document, String status, ScrapImportProgress progress) {
        try {
            document.setStatus(status);
            document.setExtractedPayloadJson(objectMapper.writeValueAsString(progress));
            document.setProcessingUpdatedAt(LocalDateTime.now());
            documentMapper.updateById(document);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("导入进度无法保存", exception);
        }
    }
}
