-- AI 助手本地演示环境的当前业务表结构。仅用于全新数据库，不用于升级已有库。
-- 先由初始化脚本创建数据库及账号；本文件不含演示账号或业务样本。
SET NAMES utf8mb4;

-- identity 服务数据库初始化；仅允许操作 identity_db。

USE identity_db;

CREATE TABLE `sys_role` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '角色ID',
  `role_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '角色名称',
  `description` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '角色描述',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='角色表';

CREATE TABLE `merchant` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '商户ID',
  `merchant_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '商户名称',
  `contact_person` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '联系人',
  `contact_phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '联系电话',
  `contact_address` varchar(256) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '联系地址',
  `region` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '所在地区',
  `cooperation_level` tinyint DEFAULT NULL COMMENT '合作等级：1-普通，2-重要，3-战略',
  `receivable_balance` decimal(18,2) NOT NULL DEFAULT '0.00' COMMENT '应收帐款余额',
  `remark` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_merchant_name` (`merchant_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='商户表';

CREATE TABLE `sys_user` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `username` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '登录用户名',
  `password` varchar(256) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '登录密码（加密存储）',
  `real_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '真实姓名',
  `phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '手机号码',
  `avatar_url` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '头像URL',
  `role_id` bigint NOT NULL COMMENT '角色ID（逻辑外键 → sys_role.id）',
  `is_enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '启用状态：0-停用，1-启用',
  `token_version` int NOT NULL DEFAULT '0' COMMENT '令牌版本，递增后全部旧Token失效',
  `is_deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除标识：0-未删除，1-已删除',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `merchant_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`),
  KEY `idx_role_id` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统用户表';

CREATE TABLE IF NOT EXISTS identity_idempotency (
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
  UNIQUE KEY `uk_identity_idempotency_request_id` (`request_id`),
  KEY `idx_identity_idempotency_expire_time` (`expire_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='身份服务幂等记录';

-- 固定角色 ID 与 RoleConstants 保持一致；仅供全新本地开发库初始化。
INSERT INTO sys_role (id, role_name, description) VALUES
(1, '系统管理员', '负责系统数据的全面维护、配置管理、权限分配'),
(2, '采购管理员', '负责进货管理全流程，包括供应商管理、采购订单、入库验收、采购对账'),
(3, '销售人员', '负责订单全过程管理，包括商户查询、报价准备、合同录入、商品推销'),
(4, '系统用户', '外部人员，可登录系统请求报价、提交订单、查询销售订单数据');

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
  KEY `idx_create_user_id` (`create_user_id`),
  KEY `idx_create_time` (`create_time`)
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
  KEY `idx_batch_id` (`batch_id`),
  KEY `idx_available_min` (`available_quantity`, `min_quantity`)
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
  KEY `idx_reference` (`reference_type`,`reference_id`),
  KEY `idx_type_time` (`change_type`, `create_time`)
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
  KEY `idx_responsible_id` (`responsible_id`),
  KEY `idx_create_time` (`create_time`)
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
