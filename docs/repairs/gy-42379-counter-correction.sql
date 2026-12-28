-- gy/customer-b only. Export affected rows and settlements first; run mysql without --force.
-- A failed CHECK aborts the mysql session and rolls back the open transaction.
CREATE TEMPORARY TABLE correction_assert (ok INT NOT NULL CHECK (ok=1));
CREATE TEMPORARY TABLE correction_plan (
  detected_at DATETIME PRIMARY KEY, asset_no VARCHAR(20), old_tested INT, old_bad INT,
  tested INT, good INT, hide_record BOOLEAN, reset_counter BOOLEAN, corrected_at DATETIME
);
INSERT INTO correction_plan VALUES
('2026-11-14 19:20:09','ZBX-1',12,9,1,1,FALSE,TRUE,'2026-11-10 19:20:09'),
('2026-11-14 19:48:51','ZBX-1',12,9,1,1,FALSE,FALSE,'2026-11-10 19:48:51'),
('2026-11-14 20:25:37','ZBX-1',13,10,13,3,TRUE,FALSE,'2026-11-14 20:25:37'),
('2026-11-14 20:27:31','ZBX-1',13,10,13,3,TRUE,FALSE,'2026-11-14 20:27:31'),
('2026-11-14 20:30:08','ZBX-1',13,10,13,3,TRUE,FALSE,'2026-11-14 20:30:08'),
('2026-11-14 20:32:05','ZBX-1',13,10,13,3,TRUE,FALSE,'2026-11-14 20:32:05'),
('2026-11-14 20:38:39','ZBX-2',8,4,8,4,TRUE,FALSE,'2026-11-14 20:38:39'),
('2026-11-14 20:43:57','ZBX-2',8,4,8,4,TRUE,FALSE,'2026-11-14 20:43:57'),
('2026-11-14 20:46:34','ZBX-2',8,4,8,4,TRUE,FALSE,'2026-11-14 20:46:34'),
('2026-11-18 16:14:54','ZBX-1',14,11,1,1,FALSE,TRUE,'2026-11-18 16:14:54'),
('2026-11-18 16:40:30','ZBX-1',15,12,2,2,FALSE,FALSE,'2026-11-18 16:40:30'),
('2026-11-18 17:00:47','ZBX-1',16,13,3,3,FALSE,FALSE,'2026-11-18 17:00:47');
START TRANSACTION;
SELECT t.id FROM qms_equipment_telemetry t
JOIN qms_equipment e ON e.id=t.equipment_id AND e.tenant_code=t.tenant_code
JOIN correction_plan p ON p.detected_at=t.device_time AND p.asset_no COLLATE utf8mb4_0900_ai_ci=e.asset_no COLLATE utf8mb4_0900_ai_ci
WHERE t.tenant_code='customer-b' AND t.material_no='42379' AND t.event_type='ZHONGBO_TEST_REPORT'
FOR UPDATE;
INSERT INTO correction_assert
SELECT COUNT(*)=12 AND COUNT(DISTINCT t.id)=12 AND COUNT(DISTINCT p.detected_at)=12
FROM qms_equipment_telemetry t
JOIN qms_equipment e ON e.id=t.equipment_id AND e.tenant_code=t.tenant_code
JOIN correction_plan p ON p.detected_at=t.device_time AND p.asset_no COLLATE utf8mb4_0900_ai_ci=e.asset_no COLLATE utf8mb4_0900_ai_ci
WHERE t.tenant_code='customer-b' AND t.material_no='42379' AND t.event_type='ZHONGBO_TEST_REPORT'
  AND t.work_order_no='26110294'
  AND JSON_EXTRACT(t.raw_payload,'$.attributes.PanelsTested')=p.old_tested
  AND JSON_EXTRACT(t.raw_payload,'$.attributes.ErrorTested')=p.old_bad
  AND COALESCE(JSON_EXTRACT(t.raw_payload,'$.attributes.qmsManualCorrection'),FALSE)=FALSE;
UPDATE qms_equipment_telemetry t
JOIN qms_equipment e ON e.id=t.equipment_id AND e.tenant_code=t.tenant_code
JOIN correction_plan p ON p.detected_at=t.device_time AND p.asset_no COLLATE utf8mb4_0900_ai_ci=e.asset_no COLLATE utf8mb4_0900_ai_ci
SET t.raw_payload=JSON_SET(t.raw_payload,
    '$.attributes.PanelsTested',p.tested,
    '$.attributes.ErrorTested',p.tested-p.good,
    '$.attributes.qmsManualCorrection',IF(p.hide_record,CAST('false' AS JSON),CAST('true' AS JSON)),
    '$.attributes.qmsHidden',IF(p.hide_record,CAST('true' AS JSON),CAST('false' AS JSON)),
    '$.attributes.qmsCounterReset',IF(p.reset_counter,CAST('true' AS JSON),CAST('false' AS JSON)),
    '$.attributes.qmsOriginalDetectionAt',DATE_FORMAT(p.detected_at,'%Y-%m-%d %H:%i:%s'),
    '$.attributes.qmsCorrectionNote','User requested material 42379 correction; oldest two records moved to 2026-11-10',
    '$.attributes.qmsCorrectedAt',DATE_FORMAT(NOW(),'%Y-%m-%d %H:%i:%s')),
    t.device_time=p.corrected_at,
    t.manual_binding_disabled=IF(p.hide_record,TRUE,t.manual_binding_disabled)
WHERE t.tenant_code='customer-b' AND t.material_no='42379' AND t.event_type='ZHONGBO_TEST_REPORT'
  AND t.work_order_no='26110294';
INSERT INTO correction_assert VALUES (ROW_COUNT()=12);
UPDATE qms_finished_test_settlement
SET first_detection_at='2026-11-10 19:20:09',last_detection_at='2026-11-10 19:20:09',
    equipment_count=1,tested_count=1,good_count=1,bad_count=0
WHERE tenant_code='customer-b' AND material_key='42379' AND work_order_no='26110294'
  AND first_detection_at='2026-11-14 19:20:09';
INSERT INTO correction_assert VALUES (ROW_COUNT()=1);
UPDATE qms_finished_test_settlement
SET equipment_count=1,tested_count=3,good_count=3,bad_count=0
WHERE tenant_code='customer-b' AND material_key='42379' AND work_order_no='26110294'
  AND first_detection_at='2026-11-18 16:14:54' AND last_detection_at='2026-11-18 17:00:47';
INSERT INTO correction_assert VALUES (ROW_COUNT()=1);
COMMIT;
SELECT 'CORRECTION_COMMITTED' AS result;
