-- Soft-delete historical duplicates in PMIS alarm/task tables (datong).
-- Keep the smallest Id per business key; mark others isDel=1.
-- Prefer batched updates (MyISAM single giant JOIN UPDATE can hang for 10+ minutes).

USE datong;

-- 1) Build id lists
DROP TABLE IF EXISTS tmp_alarm_dup_del;
CREATE TABLE tmp_alarm_dup_del (Id bigint NOT NULL PRIMARY KEY) ENGINE=InnoDB;
INSERT INTO tmp_alarm_dup_del (Id)
SELECT a.Id
FROM test_table_alarm_record a
INNER JOIN (
  SELECT alarm_code, MIN(Id) AS keep_id
  FROM test_table_alarm_record
  WHERE IFNULL(isDel, 0) = 0 AND alarm_code <> ''
  GROUP BY alarm_code
  HAVING COUNT(*) > 1
) k ON a.alarm_code = k.alarm_code AND a.Id <> k.keep_id
WHERE IFNULL(a.isDel, 0) = 0;

DROP TABLE IF EXISTS tmp_task_dup_del;
CREATE TABLE tmp_task_dup_del (Id bigint NOT NULL PRIMARY KEY) ENGINE=InnoDB;
INSERT INTO tmp_task_dup_del (Id)
SELECT t.Id
FROM test_table_task_plan t
INNER JOIN (
  SELECT task_code, MIN(Id) AS keep_id
  FROM test_table_task_plan
  WHERE IFNULL(isDel, 0) = 0 AND task_code <> ''
  GROUP BY task_code
  HAVING COUNT(*) > 1
) k ON t.task_code = k.task_code AND t.Id <> k.keep_id
WHERE IFNULL(t.isDel, 0) = 0;

-- 2) Batch soft-delete (repeat until ROW_COUNT=0), e.g. in shell:
-- while mysql ... -e "UPDATE test_table_alarm_record a JOIN (SELECT Id FROM tmp_alarm_dup_del ORDER BY Id LIMIT 8000) d ON a.Id=d.Id SET a.isDel=1; DELETE d FROM tmp_alarm_dup_del d JOIN test_table_alarm_record a ON a.Id=d.Id AND a.isDel=1; SELECT ROW_COUNT();"

-- One-shot fallback (may lock MyISAM for a long time):
-- UPDATE test_table_alarm_record a JOIN tmp_alarm_dup_del d ON a.Id=d.Id SET a.isDel=1;
-- UPDATE test_table_task_plan t JOIN tmp_task_dup_del d ON t.Id=d.Id SET t.isDel=1;

-- Verify
SELECT 'alarm_active' AS k, COUNT(*) AS v FROM test_table_alarm_record WHERE IFNULL(isDel,0)=0
UNION ALL
SELECT 'alarm_dup_codes', COUNT(*) FROM (
  SELECT alarm_code FROM test_table_alarm_record WHERE IFNULL(isDel,0)=0 AND alarm_code<>'' GROUP BY alarm_code HAVING COUNT(*)>1
) x
UNION ALL
SELECT 'task_active', COUNT(*) FROM test_table_task_plan WHERE IFNULL(isDel,0)=0
UNION ALL
SELECT 'task_dup_codes', COUNT(*) FROM (
  SELECT task_code FROM test_table_task_plan WHERE IFNULL(isDel,0)=0 AND task_code<>'' GROUP BY task_code HAVING COUNT(*)>1
) y;
