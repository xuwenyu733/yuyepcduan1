-- Phase 2: optional structured tags (nullable). Safe to re-run on MySQL 8+.
-- category / species / tags 可空，不阻挡保存；检索时仅做加权，不做硬过滤。

SET @db := DATABASE();

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'zk_smart_entry' AND COLUMN_NAME = 'category'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE zk_smart_entry ADD COLUMN category VARCHAR(64) NULL COMMENT ''知识分类'' AFTER content',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'zk_smart_entry' AND COLUMN_NAME = 'species'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE zk_smart_entry ADD COLUMN species VARCHAR(64) NULL COMMENT ''适用品种'' AFTER category',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'zk_smart_entry' AND COLUMN_NAME = 'tags'
);
SET @sql := IF(@exists = 0,
  'ALTER TABLE zk_smart_entry ADD COLUMN tags VARCHAR(255) NULL COMMENT ''自由标签，逗号分隔'' AFTER species',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
