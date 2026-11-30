-- purchase 服务数据库初始化；仅允许操作 purchase_db。

USE purchase_db;

CREATE TABLE `supplier` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '供应商ID',
  `supplier_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '供应商名称',
  `contact_person` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '联系人',
  `contact_phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '联系电话',
  `contact_address` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '联系地址',
  `cooperation_level` tinyint DEFAULT NULL COMMENT '合作等级：1-普通，2-重要，3-战略',
  `bank_name` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '开户银行',
  `bank_account` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '银行账号',
  `remark` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_supplier_name` (`supplier_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='供应商表';

CREATE TABLE `purchase_order` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '采购订单ID',
  `order_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '采购订单编号',
  `supplier_id` bigint NOT NULL COMMENT '供应商ID（逻辑外键 → supplier.id）',
  `total_amount` decimal(18,2) NOT NULL DEFAULT '0.00' COMMENT '订单总金额',
  `order_status` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'WAITING' COMMENT '订单状态：WAITING-等待入库，PARTIAL-部分入库，COMPLETED-已完成，CANCELLED-已取消',
  `delivery_date` date DEFAULT NULL COMMENT '期望交货日期',
  `create_user_id` bigint NOT NULL COMMENT '创建人ID（逻辑外键 → sys_user.id）',
  `remark` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  KEY `idx_supplier_id` (`supplier_id`),
  KEY `idx_order_status` (`order_status`),
  KEY `idx_create_user_id` (`create_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购订单表';

CREATE TABLE `purchase_order_item` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '明细ID',
  `purchase_order_id` bigint NOT NULL COMMENT '采购订单ID（逻辑外键 → purchase_order.id）',
  `sku_id` bigint NOT NULL COMMENT 'SKU ID（逻辑外键 → product_sku.id）',
  `quantity` decimal(12,2) NOT NULL COMMENT '采购数量',
  `unit_price` decimal(12,2) NOT NULL COMMENT '采购单价',
  `subtotal` decimal(18,2) NOT NULL COMMENT '小计金额（quantity × unit_price）',
  `received_quantity` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '已验收合格数量',
  `pending_receipt_quantity` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '待验收数量',
  `remark` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_purchase_order_id` (`purchase_order_id`),
  KEY `idx_sku_id` (`sku_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购订单明细表';

CREATE TABLE `purchase_receipt_event` (
  `id` bigint NOT NULL COMMENT 'RocketMQ事件ID',
  `receipt_note_id` bigint NOT NULL COMMENT '库存服务收货单ID',
  `change_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'CREATED/INSPECTED/DELETED',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '消费时间',
  PRIMARY KEY (`id`),
  KEY `idx_purchase_receipt_event_note` (`receipt_note_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购收货事件消费记录';

CREATE TABLE `purchase_settlement` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '对账ID',
  `settlement_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '对账编号',
  `purchase_order_id` bigint DEFAULT NULL COMMENT '采购订单ID（逻辑外键 → purchase_order.id）',
  `supplier_id` bigint NOT NULL COMMENT '供应商ID（逻辑外键 → supplier.id）',
  `total_order_amount` decimal(18,2) NOT NULL DEFAULT '0.00' COMMENT '采购订单总金额',
  `total_received_amount` decimal(18,2) NOT NULL DEFAULT '0.00' COMMENT '已入库总金额',
  `payable_amount` decimal(18,2) NOT NULL DEFAULT '0.00' COMMENT '应付金额',
  `total_paid_amount` decimal(18,2) NOT NULL DEFAULT '0.00' COMMENT '已付款总金额',
  `total_unpaid_amount` decimal(18,2) NOT NULL DEFAULT '0.00' COMMENT '未付款总金额',
  `settlement_status` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT '对账状态：PENDING-待对账，MATCHED-已对平，UNMATCHED-有差异，CONFIRMED-已确认',
  `payment_status` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'UNPAID' COMMENT '付款状态：UNPAID-未付款，PARTIAL_PAID-部分付款，PAID-已付清',
  `remark` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_settlement_no` (`settlement_no`),
  UNIQUE KEY `uk_purchase_order_id` (`purchase_order_id`),
  KEY `idx_supplier_id` (`supplier_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购对账表';

CREATE TABLE IF NOT EXISTS `purchase_payment_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '付款记录ID',
  `settlement_id` bigint NOT NULL COMMENT '采购对账单ID（逻辑外键 → purchase_settlement.id）',
  `purchase_order_id` bigint NOT NULL COMMENT '采购订单ID（逻辑外键 → purchase_order.id）',
  `supplier_id` bigint NOT NULL COMMENT '供应商ID（逻辑外键 → supplier.id）',
  `payment_amount` decimal(18,2) NOT NULL COMMENT '本次付款金额',
  `payment_time` datetime NOT NULL COMMENT '付款时间',
  `payment_method` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '付款方式',
  `operator_id` bigint DEFAULT NULL COMMENT '操作人ID（逻辑外键 → sys_user.id）',
  `remark` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_settlement_id` (`settlement_id`),
  KEY `idx_purchase_order_id` (`purchase_order_id`),
  KEY `idx_supplier_id` (`supplier_id`),
  KEY `idx_payment_time` (`payment_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购付款记录表';

CREATE TABLE IF NOT EXISTS purchase_idempotency (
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
  UNIQUE KEY `uk_purchase_idempotency_request_id` (`request_id`),
  KEY `idx_purchase_idempotency_expire_time` (`expire_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='采购服务幂等记录';


CREATE TABLE IF NOT EXISTS ai_document_request (
  request_id char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '获批方案下单分组的稳定请求号',
  user_id bigint NOT NULL COMMENT '可信登录用户',
  request_json mediumtext NOT NULL COMMENT '获批参数快照',
  result_json mediumtext NULL COMMENT '真实单据回执，与单据同事务提交',
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI单据幂等回执';
