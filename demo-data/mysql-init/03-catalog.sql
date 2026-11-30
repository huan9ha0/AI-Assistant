-- catalog 服务数据库初始化；仅允许操作 catalog_db。

USE catalog_db;

CREATE TABLE `product` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '商品ID',
  `product_name` varchar(256) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '商品名称',
  `unit` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '计量单位，如个、箱、kg',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '商品描述',
  `is_enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '启用状态：0-停用，1-启用',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_product_name` (`product_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='商品表';

CREATE TABLE `product_sku` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'SKU ID',
  `product_id` bigint NOT NULL COMMENT '商品ID（逻辑外键 → product.id）',
  `sku_code` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SKU 编码（唯一标识）',
  `sku_name` varchar(256) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SKU 名称',
  `spec` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '规格型号，如500ml×24瓶',
  `purchase_price` decimal(12,2) DEFAULT NULL COMMENT '采购单价',
  `sales_price` decimal(12,2) DEFAULT NULL COMMENT '销售单价',
  `image_url` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '商品图片URL',
  `is_enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '启用状态：0-停用，1-启用',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sku_code` (`sku_code`),
  KEY `idx_product_id` (`product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='SKU表';
