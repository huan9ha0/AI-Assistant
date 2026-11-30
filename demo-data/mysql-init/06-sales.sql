-- sales 服务数据库初始化；仅允许操作 sales_db。

USE sales_db;

CREATE TABLE `sales_order` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '销售订单ID',
  `order_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '销售订单编号',
  `merchant_id` bigint NOT NULL COMMENT '商户ID（逻辑外键 → merchant.id，客户方）',
  `contract_id` bigint DEFAULT NULL COMMENT '关联合同ID（逻辑外键 → contract.id）',
  `total_amount` decimal(18,2) NOT NULL DEFAULT '0.00' COMMENT '总金额',
  `valid_until` date DEFAULT NULL COMMENT '报价有效期截止日期',
  `payment_terms` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '付款条件',
  `order_status` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'QUOTATION_REQUEST' COMMENT '状态：QUOTATION_REQUEST-报价请求，PENDING_ACCEPT-待接受，ACCEPTED-已接受，PENDING_SIGN-待签字，PREPARING-备货中，SHIPPED-已发货，SIGNED-已签收，COMPLETED-已完成，CANCELLED-已取消',
  `create_user_id` bigint NOT NULL COMMENT '创建人ID（逻辑外键 → sys_user.id，发起请求的客户）',
  `responsible_id` bigint DEFAULT NULL COMMENT '负责人ID（逻辑外键 → sys_user.id，负责该单的销售管理员）',
  `remark` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注（销售管理员填写的说明或拒绝理由）',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  KEY `idx_merchant_id` (`merchant_id`),
  KEY `idx_contract_id` (`contract_id`),
  KEY `idx_order_status` (`order_status`),
  KEY `idx_create_user_id` (`create_user_id`),
  KEY `idx_responsible_id` (`responsible_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='销售订单表（含报价功能，由状态区分阶段）';

CREATE TABLE `contract` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '合同ID',
  `contract_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '合同编号',
  `merchant_id` bigint NOT NULL COMMENT '商户ID（逻辑外键 → merchant.id，签约方）',
  `contract_name` varchar(256) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '合同名称',
  `total_amount` decimal(18,2) NOT NULL DEFAULT '0.00' COMMENT '合同金额',
  `effective_date` date DEFAULT NULL COMMENT '生效日期（草稿时可空，合同生效时自动设为当天）',
  `expiry_date` date NOT NULL COMMENT '截止日期',
  `contract_status` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT' COMMENT '状态：DRAFT-草稿，PENDING_CONFIRMATION-待签字，EFFECTIVE-生效中，REJECTED-已拒绝，EXPIRED-已过期，TERMINATED-已终止',
  `sales_order_id` bigint DEFAULT NULL COMMENT '关联销售订单ID（逻辑外键 → sales_order.id）',
  `contact_user_id` bigint DEFAULT NULL COMMENT '经办人ID（逻辑外键 → sys_user.id，即发起报价请求的客户）',
  `create_user_id` bigint NOT NULL COMMENT '创建人ID（逻辑外键 → sys_user.id，销售人员）',
  `remark` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_contract_no` (`contract_no`),
  KEY `idx_merchant_id` (`merchant_id`),
  KEY `idx_sales_order_id` (`sales_order_id`),
  KEY `idx_create_user_id` (`create_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='销售合同表';

CREATE TABLE `sales_order_item` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '明细ID',
  `sales_order_id` bigint NOT NULL COMMENT '销售订单ID（逻辑外键 → sales_order.id）',
  `sku_id` bigint NOT NULL COMMENT 'SKU ID（逻辑外键 → product_sku.id）',
  `quantity` decimal(12,2) NOT NULL COMMENT '销售数量',
  `unit_price` decimal(12,2) NOT NULL COMMENT '单价（客户发起报价时填写期望单价，销售管理员可修改为最终定价）',
  `subtotal` decimal(18,2) NOT NULL COMMENT '小计金额（quantity × unit_price）',
  `remark` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_sales_order_id` (`sales_order_id`),
  KEY `idx_sku_id` (`sku_id`),
  UNIQUE KEY `uk_sales_order_item_order_sku` (`sales_order_id`, `sku_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='销售订单明细表';

CREATE TABLE IF NOT EXISTS sales_idempotency (
  `id` bigint NOT NULL COMMENT '幂等记录ID',
  `request_id` varchar(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '客户端 Idempotency-Key',
  `operation` varchar(160) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '业务操作标识',
  `user_id` bigint DEFAULT NULL COMMENT '可信用户ID，注册等公开操作可为空',
  `request_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '请求摘要',
  `status` varchar(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'PROCESSING/SUCCESS',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `expire_time` datetime NOT NULL COMMENT '记录清理时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sales_idempotency_request_id` (`request_id`),
  KEY `idx_sales_idempotency_expire_time` (`expire_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='销售服务幂等记录';

CREATE TABLE `mq_transaction` (
  `event_id` bigint NOT NULL,
  `topic` varchar(128) NOT NULL,
  `payload` json NOT NULL,
  `state` varchar(16) NOT NULL,
  `delivery_state` varchar(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SENDING/SENT/FAILED/CANCELLED',
  `retry_count` int NOT NULL DEFAULT 0,
  `next_retry_time` datetime NULL,
  `last_error` varchar(512) NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`event_id`),
  KEY `idx_mq_transaction_delivery` (`state`,`delivery_state`,`next_retry_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='销售事务消息';

CREATE TABLE `mq_consumption` (
  `consumer_key` varchar(80) NOT NULL,
  `event_id` bigint NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`consumer_key`, `event_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='销售消息消费记录';
