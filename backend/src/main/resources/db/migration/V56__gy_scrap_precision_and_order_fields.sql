SET @gy_has_panel_count = (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'qms_work_order' AND column_name = 'panel_count');
SET @gy_add_panel_count = IF(@gy_has_panel_count = 0,
    'ALTER TABLE qms_work_order ADD COLUMN panel_count INT NULL',
    'SELECT 1');
PREPARE gy_panel_stmt FROM @gy_add_panel_count;
EXECUTE gy_panel_stmt;
DEALLOCATE PREPARE gy_panel_stmt;

SET @gy_has_warehouse_status_label = (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'qms_work_order' AND column_name = 'warehouse_status_label');
SET @gy_add_warehouse_status_label = IF(@gy_has_warehouse_status_label = 0,
    'ALTER TABLE qms_work_order ADD COLUMN warehouse_status_label VARCHAR(80) NULL',
    'SELECT 1');
PREPARE gy_warehouse_stmt FROM @gy_add_warehouse_status_label;
EXECUTE gy_warehouse_stmt;
DEALLOCATE PREPARE gy_warehouse_stmt;

ALTER TABLE qms_work_order
    MODIFY COLUMN single_pcs_area DECIMAL(20, 8) NULL;

ALTER TABLE qms_nonconformity_detail
    MODIFY COLUMN single_pcs_area DECIMAL(20, 8) NULL,
    MODIFY COLUMN scrap_area DECIMAL(20, 8) NULL;

SET @gy_has_array_count = (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'qms_work_order' AND column_name = 'erp_array_count');
SET @gy_backfill_array = IF(@gy_has_array_count > 0,
    'UPDATE qms_work_order SET panel_count = CAST(erp_array_count AS UNSIGNED) WHERE erp_array_count REGEXP ''^[0-9]+$''',
    'SELECT 1');
PREPARE gy_array_stmt FROM @gy_backfill_array;
EXECUTE gy_array_stmt;
DEALLOCATE PREPARE gy_array_stmt;

SET @gy_has_erp_area = (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'qms_work_order' AND column_name = 'erp_single_pcs_area');
SET @gy_backfill_area = IF(@gy_has_erp_area > 0,
    'UPDATE qms_work_order SET single_pcs_area = CAST(erp_single_pcs_area AS DECIMAL(20, 8)) WHERE erp_single_pcs_area REGEXP ''^[0-9]+([.][0-9]+)?$''',
    'SELECT 1');
PREPARE gy_area_stmt FROM @gy_backfill_area;
EXECUTE gy_area_stmt;
DEALLOCATE PREPARE gy_area_stmt;

SET @gy_has_erp_status = (SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'qms_work_order' AND column_name = 'erp_receipt_already_batch_closed');
SET @gy_backfill_status = IF(@gy_has_erp_status > 0,
    'UPDATE qms_work_order SET warehouse_status_label = erp_receipt_already_batch_closed WHERE erp_receipt_already_batch_closed IS NOT NULL',
    'SELECT 1');
PREPARE gy_status_stmt FROM @gy_backfill_status;
EXECUTE gy_status_stmt;
DEALLOCATE PREPARE gy_status_stmt;

UPDATE qms_nonconformity_detail detail
JOIN qms_work_order work_order ON work_order.id COLLATE utf8mb4_0900_ai_ci = detail.work_order_id COLLATE utf8mb4_0900_ai_ci
    AND work_order.tenant_code COLLATE utf8mb4_0900_ai_ci = detail.tenant_code COLLATE utf8mb4_0900_ai_ci
SET detail.single_pcs_area = work_order.single_pcs_area
WHERE work_order.single_pcs_area IS NOT NULL;
