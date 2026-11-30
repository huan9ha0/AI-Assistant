#!/bin/sh
set -eu

: "${MYSQL_ROOT_PASSWORD:?MYSQL_ROOT_PASSWORD 必须配置}"

# 业务表在 03-06 脚本创建完成后，再授予精确到表的只读权限。
MYSQL_PWD="${MYSQL_ROOT_PASSWORD}" mysql --protocol=socket -uroot <<'SQL'
REVOKE ALL PRIVILEGES, GRANT OPTION FROM 'ai_investigator_ro'@'%';
GRANT SELECT ON catalog_db.product TO 'ai_investigator_ro'@'%';
GRANT SELECT ON catalog_db.product_sku TO 'ai_investigator_ro'@'%';
GRANT SELECT ON purchase_db.supplier TO 'ai_investigator_ro'@'%';
GRANT SELECT ON purchase_db.purchase_order TO 'ai_investigator_ro'@'%';
GRANT SELECT ON purchase_db.purchase_order_item TO 'ai_investigator_ro'@'%';
GRANT SELECT ON inventory_db.warehouse TO 'ai_investigator_ro'@'%';
GRANT SELECT ON inventory_db.inventory_batch TO 'ai_investigator_ro'@'%';
GRANT SELECT ON inventory_db.warehouse_inventory TO 'ai_investigator_ro'@'%';
GRANT SELECT ON inventory_db.inventory_log TO 'ai_investigator_ro'@'%';
GRANT SELECT ON inventory_db.outbound_note TO 'ai_investigator_ro'@'%';
GRANT SELECT ON inventory_db.outbound_note_item TO 'ai_investigator_ro'@'%';
GRANT SELECT ON inventory_db.receipt_note TO 'ai_investigator_ro'@'%';
GRANT SELECT ON inventory_db.receipt_note_item TO 'ai_investigator_ro'@'%';
GRANT SELECT ON inventory_db.transfer_order TO 'ai_investigator_ro'@'%';
GRANT SELECT ON sales_db.sales_order TO 'ai_investigator_ro'@'%';
GRANT SELECT ON sales_db.sales_order_item TO 'ai_investigator_ro'@'%';
GRANT SELECT ON sales_db.contract TO 'ai_investigator_ro'@'%';
FLUSH PRIVILEGES;
SQL
