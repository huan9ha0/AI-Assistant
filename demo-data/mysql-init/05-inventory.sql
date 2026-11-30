-- inventory 服务数据库初始化；仅允许操作 inventory_db。

USE inventory_db;

CREATE TABLE `warehouse` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '仓库ID',
  `warehouse_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '仓库名称',
  `warehouse_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '仓库编码',
  `address` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '仓库地址',
  `contact_person` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '负责人',
  `contact_phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '联系电话',
  `is_enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '启用状态：0-停用，1-启用',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_warehouse_code` (`warehouse_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='仓库表';

CREATE TABLE `inventory_batch` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '批次ID',
  `sku_id` bigint NOT NULL COMMENT 'SKU ID（逻辑外键 → product_sku.id）',
  `batch_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '批次号',
  `production_date` date DEFAULT NULL COMMENT '生产日期',
  `shelf_life_days` int DEFAULT NULL COMMENT '保质期（天数）',
  `expiry_date` date DEFAULT NULL COMMENT '过期日期',
  `purchase_date` date DEFAULT NULL COMMENT '进货日期',
  `purchase_unit_price` decimal(18,2) DEFAULT NULL COMMENT '批次采购单价',
  `remark` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sku_batch` (`sku_id`,`batch_no`),
  KEY `idx_sku_id` (`sku_id`),
  KEY `idx_expiry_date` (`expiry_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='批次表';

CREATE TABLE `warehouse_inventory` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '库存ID',
  `warehouse_id` bigint NOT NULL COMMENT '仓库ID（逻辑外键 → warehouse.id）',
  `sku_id` bigint NOT NULL COMMENT 'SKU ID（逻辑外键 → product_sku.id）',
  `batch_id` bigint NOT NULL COMMENT '批次ID（逻辑外键 → inventory_batch.id）',
  `quantity` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '当前库存数量',
  `locked_quantity` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '锁定数量（已下单未出库）',
  `available_quantity` decimal(12,2) NOT NULL DEFAULT '0.00' COMMENT '可用数量（quantity - locked_quantity）',
  `min_quantity` decimal(12,2) DEFAULT NULL COMMENT '库存预警下限',
  `max_quantity` decimal(12,2) DEFAULT NULL COMMENT '库存预警上限',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_warehouse_sku_batch` (`warehouse_id`,`sku_id`,`batch_id`),
  KEY `idx_warehouse_id` (`warehouse_id`),
  KEY `idx_sku_id` (`sku_id`),
  KEY `idx_batch_id` (`batch_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='库存表';

CREATE TABLE `inventory_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  `warehouse_id` bigint NOT NULL COMMENT '仓库ID（逻辑外键 → warehouse.id）',
  `sku_id` bigint NOT NULL COMMENT 'SKU ID（逻辑外键 → product_sku.id）',
  `batch_id` bigint NOT NULL COMMENT '批次ID（逻辑外键 → inventory_batch.id）',
  `change_type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '变动类型：PURCHASE_IN-采购入库，SALES_FREEZE-销售冻结，SALES_OUT-销售出库，SALES_UNFREEZE-销售解冻，TRANSFER_IN-调拨入库，TRANSFER_OUT-调拨出库，ADJUSTMENT-盘点调整，RETURN_OUT-退货出库',
  `change_quantity` decimal(12,2) NOT NULL COMMENT '变动数量（正数为增加，负数为减少）',
  `before_quantity` decimal(12,2) NOT NULL COMMENT '变动前数量',
  `after_quantity` decimal(12,2) NOT NULL COMMENT '变动后数量',
  `reference_type` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '关联单据类型，如PURCHASE_ORDER、SALES_ORDER、RECEIPT_NOTE',
  `reference_id` bigint DEFAULT NULL COMMENT '关联单据ID',
  `remark` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_warehouse_id` (`warehouse_id`),
  KEY `idx_sku_id` (`sku_id`),
  KEY `idx_batch_id` (`batch_id`),
  KEY `idx_create_time` (`create_time`),
  KEY `idx_reference` (`reference_type`,`reference_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='库存变动日志表';

CREATE TABLE `inventory_count` (
  `id` bigint NOT NULL COMMENT '主键ID',
  `count_no` varchar(50) DEFAULT NULL COMMENT '盘点单号',
  `warehouse_id` bigint DEFAULT NULL COMMENT '盘点仓库ID',
  `count_type` varchar(32) DEFAULT 'FULL' COMMENT '盘点类型：FULL全盘 SPOT抽盘',
  `count_status` varchar(32) DEFAULT 'PENDING' COMMENT '盘点状态：PENDING待审核 APPROVED已通过 REJECTED已驳回',
  `total_diff_quantity` decimal(18,2) NOT NULL DEFAULT '0.00' COMMENT '总差异数量',
  `create_user_id` bigint DEFAULT NULL COMMENT '创建人ID',
  `approve_user_id` bigint DEFAULT NULL COMMENT '审核人ID',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_count_no` (`count_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='盘点单';

CREATE TABLE `inventory_count_item` (
  `id` bigint NOT NULL COMMENT '主键ID',
  `count_id` bigint NOT NULL COMMENT '盘点单ID',
  `warehouse_inventory_id` bigint DEFAULT NULL COMMENT '仓库库存ID',
  `sku_id` bigint DEFAULT NULL COMMENT 'SKU ID',
  `batch_id` bigint NOT NULL COMMENT '批次ID',
  `system_quantity` decimal(18,2) DEFAULT '0.00' COMMENT '系统数量',
  `actual_quantity` decimal(18,2) DEFAULT '0.00' COMMENT '实际数量',
  `diff_quantity` decimal(18,2) DEFAULT '0.00' COMMENT '差异数量',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识',
  PRIMARY KEY (`id`),
  KEY `idx_count_id` (`count_id`),
  KEY `idx_warehouse_inventory_id` (`warehouse_inventory_id`),
  KEY `idx_sku_id` (`sku_id`),
  KEY `idx_batch_id` (`batch_id`),
  UNIQUE KEY `uk_count_inventory` (`count_id`,`warehouse_inventory_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='盘点单明细';

CREATE TABLE `receipt_note` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '入库单ID',
  `receipt_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '入库单编号',
  `purchase_order_id` bigint DEFAULT NULL COMMENT '关联采购订单ID（逻辑外键 → purchase_order.id）',
  `warehouse_id` bigint NOT NULL COMMENT '入库仓库ID（逻辑外键 → warehouse.id）',
  `supplier_id` bigint NOT NULL COMMENT '供应商ID（逻辑外键 → supplier.id）',
  `receipt_type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PURCHASE' COMMENT '入库类型：PURCHASE-采购入库，RETURN-退货入库，TRANSFER-调拨入库',
  `inspection_status` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT '验收状态：PENDING-待验收，PASSED-合格，PARTIAL_PASSED-部分合格，FAILED-不合格',
  `inspector_id` bigint DEFAULT NULL COMMENT '验收人ID（逻辑外键 → sys_user.id）',
  `inspection_time` datetime DEFAULT NULL COMMENT '验收时间',
  `create_user_id` bigint NOT NULL COMMENT '创建人ID（逻辑外键 → sys_user.id）',
  `remark` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_receipt_no` (`receipt_no`),
  KEY `idx_purchase_order_id` (`purchase_order_id`),
  KEY `idx_warehouse_id` (`warehouse_id`),
  KEY `idx_supplier_id` (`supplier_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='入库单表';

CREATE TABLE `receipt_note_item` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '明细ID',
  `receipt_note_id` bigint NOT NULL COMMENT '入库单ID（逻辑外键 → receipt_note.id）',
  `sku_id` bigint NOT NULL COMMENT 'SKU ID（逻辑外键 → product_sku.id）',
  `quantity` decimal(12,2) NOT NULL COMMENT '到货数量',
  `unit_price` decimal(12,2) DEFAULT NULL COMMENT '入库单价（取自采购订单或手动录入）',
  `subtotal` decimal(18,2) DEFAULT NULL COMMENT '小计金额',
  `batch_no` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '批次号',
  `production_date` date DEFAULT NULL COMMENT '生产日期',
  `expiry_date` date DEFAULT NULL COMMENT '有效期',
  `passed_quantity` decimal(18,2) DEFAULT NULL COMMENT '验收合格数量',
  `failed_quantity` decimal(18,2) DEFAULT NULL COMMENT '验收不合格数量',
  `inspection_result` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '验收结果：PASSED-合格，FAILED-不合格，PARTIAL_PASSED-部分合格',
  `inspection_remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '验收备注',
  `remark` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_receipt_note_id` (`receipt_note_id`),
  KEY `idx_sku_id` (`sku_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='入库单明细表';

CREATE TABLE `outbound_note` (
  `id` bigint NOT NULL COMMENT '出库单ID',
  `outbound_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '出库单编号',
  `source_type` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '来源类型：SALES_ORDER/TRANSFER_ORDER/PURCHASE_RETURN/ADJUSTMENT/OTHER',
  `source_id` bigint DEFAULT NULL COMMENT '来源单据ID',
  `warehouse_id` bigint NOT NULL COMMENT '出库仓库ID',
  `outbound_type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '出库类型：SALES_OUT/TRANSFER_OUT/RETURN_OUT/ADJUST_OUT/OTHER_OUT',
  `outbound_status` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT' COMMENT '出库状态：DRAFT草稿/PENDING待出库/CANCELLED已取消',
  `create_user_id` bigint NOT NULL COMMENT '创建人ID',
  `ship_user_id` bigint DEFAULT NULL COMMENT '确认出库人ID，预留',
  `ship_time` datetime DEFAULT NULL COMMENT '确认出库时间，预留',
  `remark` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除：0未删除，1已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_outbound_no` (`outbound_no`),
  KEY `idx_warehouse_id` (`warehouse_id`),
  KEY `idx_source` (`source_type`,`source_id`),
  KEY `idx_outbound_status` (`outbound_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='出库单主表';

CREATE TABLE `outbound_note_item` (
  `id` bigint NOT NULL COMMENT '出库明细ID',
  `outbound_note_id` bigint NOT NULL COMMENT '出库单ID',
  `source_item_id` bigint DEFAULT NULL COMMENT '来源单据明细ID',
  `sku_id` bigint NOT NULL COMMENT 'SKU ID',
  `batch_id` bigint DEFAULT NULL COMMENT '批次ID，基础管理阶段可选',
  `planned_quantity` decimal(12,2) NOT NULL COMMENT '计划出库数量',
  `actual_quantity` decimal(12,2) DEFAULT NULL COMMENT '实际出库数量，预留',
  `unit_cost` decimal(18,2) DEFAULT NULL COMMENT '成本单价快照，预留',
  `cost_amount` decimal(18,2) DEFAULT NULL COMMENT '成本金额，预留',
  `remark` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_outbound_note_id` (`outbound_note_id`),
  KEY `idx_source_item_id` (`source_item_id`),
  KEY `idx_sku_id` (`sku_id`),
  KEY `idx_batch_id` (`batch_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='出库单明细表';

CREATE TABLE IF NOT EXISTS `transfer_order` (
  `id` bigint NOT NULL COMMENT '调拨单ID',
  `transfer_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '调拨单编号',
  `outbound_note_id` bigint NOT NULL COMMENT '关联调拨出库单ID（逻辑外键 → outbound_note.id）',
  `receipt_note_id` bigint DEFAULT NULL COMMENT '关联调拨入库单ID（逻辑外键 → receipt_note.id）',
  `source_warehouse_id` bigint NOT NULL COMMENT '调出仓库ID（逻辑外键 → warehouse.id）',
  `target_warehouse_id` bigint NOT NULL COMMENT '调入仓库ID（逻辑外键 → warehouse.id）',
  `transfer_status` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING_RECEIPT' COMMENT '调拨状态：PENDING_RECEIPT-待入库，COMPLETED-已完成，CANCELLED-已取消',
  `create_user_id` bigint NOT NULL COMMENT '创建人ID（逻辑外键 → sys_user.id）',
  `complete_time` datetime DEFAULT NULL COMMENT '完成时间',
  `remark` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_transfer_no` (`transfer_no`),
  UNIQUE KEY `uk_outbound_note_id` (`outbound_note_id`),
  UNIQUE KEY `uk_receipt_note_id` (`receipt_note_id`),
  KEY `idx_source_warehouse_id` (`source_warehouse_id`),
  KEY `idx_target_warehouse_id` (`target_warehouse_id`),
  KEY `idx_transfer_status` (`transfer_status`),
  KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='轻量调拨关联单';

CREATE TABLE IF NOT EXISTS inventory_idempotency (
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
  UNIQUE KEY `uk_inventory_idempotency_request_id` (`request_id`),
  KEY `idx_inventory_idempotency_expire_time` (`expire_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='库存服务幂等记录';

CREATE TABLE IF NOT EXISTS mq_transaction (
  `event_id` bigint NOT NULL COMMENT '事务消息事件ID',
  `topic` varchar(128) NOT NULL COMMENT 'Topic',
  `payload` json NOT NULL COMMENT '消息原文，用于人工重放',
  `state` varchar(16) NOT NULL COMMENT 'PREPARED/COMMITTED/ROLLED_BACK',
  `delivery_state` varchar(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SENDING/SENT/FAILED/CANCELLED',
  `retry_count` int NOT NULL DEFAULT 0,
  `next_retry_time` datetime NULL,
  `last_error` varchar(512) NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`event_id`),
  KEY `idx_mq_transaction_state_time` (`state`,`create_time`),
  KEY `idx_mq_transaction_delivery` (`state`,`delivery_state`,`next_retry_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='库存服务事务消息事实记录';

CREATE TABLE IF NOT EXISTS mq_consumption (
  `id` bigint NOT NULL COMMENT '主键ID',
  `consumer_key` varchar(64) NOT NULL COMMENT '消费者业务标识',
  `event_id` bigint NOT NULL COMMENT '消息事件ID',
  `business_id` bigint NOT NULL COMMENT '关联销售订单ID',
  `success` tinyint(1) NOT NULL COMMENT '冻结是否成功',
  `reason` varchar(256) DEFAULT NULL COMMENT '失败原因',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_mq_consumption_consumer_event` (`consumer_key`,`event_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='库存服务消息消费去重及冻结结果';


CREATE TABLE IF NOT EXISTS ai_document_request (
  request_id char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '获批方案下单分组的稳定请求号',
  user_id bigint NOT NULL COMMENT '可信登录用户',
  request_json mediumtext NOT NULL COMMENT '获批参数快照',
  result_json mediumtext NULL COMMENT '真实单据回执，与单据同事务提交',
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI单据幂等回执';
