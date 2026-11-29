-- 软删除 yudao1.zk_device_alarm 中的历史重复告警记录
-- 规则：按 (tenant_id, warn_name, warn_content) 去重（忽略历史 dept_id / pond_detail_num 差异），
-- 每组保留 1 条（优先保留已处置 status=1 的记录，其次保留最新 id），其余标记 deleted = b'1'。
-- 可重复执行（幂等）。

UPDATE zk_device_alarm a
JOIN (
  SELECT id FROM (
    SELECT
      id,
      ROW_NUMBER() OVER (
        PARTITION BY
          IFNULL(tenant_id, 1),
          TRIM(IFNULL(warn_name, '')),
          TRIM(IFNULL(warn_content, ''))
        ORDER BY
          CASE WHEN status = 1 THEN 0 ELSE 1 END ASC,
          id DESC
      ) AS rn
    FROM zk_device_alarm
    WHERE deleted = b'0'
  ) ranked
  WHERE rn > 1
) dup ON a.id = dup.id
SET a.deleted = b'1';
