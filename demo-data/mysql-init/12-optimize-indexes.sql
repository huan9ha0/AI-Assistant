-- =============================================================
-- 查询优化索引
-- 服务于 AI 助手的聚合与预警查询；幂等（已存在则跳过）
-- =============================================================

USE inventory_db;

-- 低库存预警：WHERE available_quantity < min_quantity
SET @exist := (SELECT COUNT(*) FROM information_schema.statistics
               WHERE table_schema = 'inventory_db' AND table_name = 'warehouse_inventory'
                 AND index_name = 'idx_available_min');
SET @sql := IF(@exist = 0,
    'ALTER TABLE warehouse_inventory ADD INDEX idx_available_min (available_quantity, min_quantity)',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 销量统计：WHERE change_type = 'SALES_OUT' AND create_time BETWEEN ...
SET @exist := (SELECT COUNT(*) FROM information_schema.statistics
               WHERE table_schema = 'inventory_db' AND table_name = 'inventory_log'
                 AND index_name = 'idx_type_time');
SET @sql := IF(@exist = 0,
    'ALTER TABLE inventory_log ADD INDEX idx_type_time (change_type, create_time)',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 临期批次：WHERE expiry_date BETWEEN ...
SET @exist := (SELECT COUNT(*) FROM information_schema.statistics
               WHERE table_schema = 'inventory_db' AND table_name = 'inventory_batch'
                 AND index_name = 'idx_expiry_date');
SET @sql := IF(@exist = 0,
    'ALTER TABLE inventory_batch ADD INDEX idx_expiry_date (expiry_date)',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 销售按时间聚合
USE sales_db;
SET @exist := (SELECT COUNT(*) FROM information_schema.statistics
               WHERE table_schema = 'sales_db' AND table_name = 'sales_order'
                 AND index_name = 'idx_create_time');
SET @sql := IF(@exist = 0,
    'ALTER TABLE sales_order ADD INDEX idx_create_time (create_time)',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 采购按时间聚合
USE purchase_db;
SET @exist := (SELECT COUNT(*) FROM information_schema.statistics
               WHERE table_schema = 'purchase_db' AND table_name = 'purchase_order'
                 AND index_name = 'idx_create_time');
SET @sql := IF(@exist = 0,
    'ALTER TABLE purchase_order ADD INDEX idx_create_time (create_time)',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
