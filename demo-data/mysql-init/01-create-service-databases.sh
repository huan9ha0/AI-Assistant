#!/bin/sh
set -eu

: "${MYSQL_ROOT_PASSWORD:?MYSQL_ROOT_PASSWORD 必须配置}"
: "${SERVICE_DB_PASSWORD:?SERVICE_DB_PASSWORD 必须配置}"
: "${AI_INVESTIGATOR_DB_PASSWORD:?AI_INVESTIGATOR_DB_PASSWORD 必须配置}"

# 通过 Base64 传递服务密码，避免特殊字符破坏初始化 SQL。
password_base64="$(printf '%s' "${SERVICE_DB_PASSWORD}" | base64 | tr -d '\r\n')"
investigator_password_base64="$(printf '%s' "${AI_INVESTIGATOR_DB_PASSWORD}" | base64 | tr -d '\r\n')"

MYSQL_PWD="${MYSQL_ROOT_PASSWORD}" mysql --protocol=socket -uroot <<SQL
CREATE DATABASE IF NOT EXISTS identity_db DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS catalog_db DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS purchase_db DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS inventory_db DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS sales_db DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS ai_db DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_unicode_ci;

SET @service_password = CONVERT(FROM_BASE64('${password_base64}') USING utf8mb4);
SET @investigator_password = CONVERT(FROM_BASE64('${investigator_password_base64}') USING utf8mb4);

SET @sql = CONCAT("CREATE USER IF NOT EXISTS 'identity_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("ALTER USER 'identity_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("CREATE USER IF NOT EXISTS 'catalog_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("ALTER USER 'catalog_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("CREATE USER IF NOT EXISTS 'purchase_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("ALTER USER 'purchase_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("CREATE USER IF NOT EXISTS 'inventory_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("ALTER USER 'inventory_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("CREATE USER IF NOT EXISTS 'sales_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("ALTER USER 'sales_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("CREATE USER IF NOT EXISTS 'ai_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("ALTER USER 'ai_user'@'%' IDENTIFIED BY ", QUOTE(@service_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("CREATE USER IF NOT EXISTS 'ai_investigator_ro'@'%' IDENTIFIED BY ", QUOTE(@investigator_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = CONCAT("ALTER USER 'ai_investigator_ro'@'%' IDENTIFIED BY ", QUOTE(@investigator_password));
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

GRANT ALL PRIVILEGES ON identity_db.* TO 'identity_user'@'%';
GRANT ALL PRIVILEGES ON catalog_db.* TO 'catalog_user'@'%';
GRANT ALL PRIVILEGES ON purchase_db.* TO 'purchase_user'@'%';
GRANT ALL PRIVILEGES ON inventory_db.* TO 'inventory_user'@'%';
GRANT ALL PRIVILEGES ON sales_db.* TO 'sales_user'@'%';
GRANT ALL PRIVILEGES ON ai_db.* TO 'ai_user'@'%';
REVOKE ALL PRIVILEGES, GRANT OPTION FROM 'ai_investigator_ro'@'%';
FLUSH PRIVILEGES;
SQL
# 结束标记：Windows PowerShell 通过管道传输时会给最后一行补 CRLF。
