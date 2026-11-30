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
