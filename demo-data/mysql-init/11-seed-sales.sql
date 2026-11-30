-- =============================================================
-- 测试种子数据 4/4：合同、销售订单
-- 覆盖全部 9 种订单状态，用于测试状态查询与流转分析
-- 约束保证：total_amount = Σ subtotal；进行中订单与库存 locked_quantity 对应
-- =============================================================

USE sales_db;

-- ---------- 合同 ----------
INSERT INTO contract (id, contract_no, merchant_id, contract_name, total_amount, effective_date, expiry_date, contract_status, contact_user_id, create_user_id, remark) VALUES
(1, 'CT-20260801-001', 1, '星辰便利 2026 年度采购框架合同', 300000.00, DATE_SUB(CURDATE(), INTERVAL 116 DAY), DATE_ADD(CURDATE(), INTERVAL 249 DAY), 'EFFECTIVE', 4, 3, '年度框架，月均 2.5 万'),
(2, 'CT-20260915-002', 2, '云海办公 2026 办公设备供货合同',   150000.00, DATE_SUB(CURDATE(), INTERVAL 71 DAY),  DATE_ADD(CURDATE(), INTERVAL 294 DAY), 'EFFECTIVE', 4, 3, '含笔记本、显示器等办公设备'),
(3, 'CT-20261101-003', 3, '优选生活 快消品季度供货合同',       80000.00, NULL,                                  DATE_ADD(CURDATE(), INTERVAL 67 DAY),  'PENDING_CONFIRMATION', 4, 3, '待客户签字确认');

-- ---------- 销售订单 ----------
INSERT INTO sales_order (id, order_no, merchant_id, contract_id, total_amount, valid_until, payment_terms, order_status, create_user_id, responsible_id, remark, create_time) VALUES
-- 已完成（对应库存流水 SALES_OUT）
(1,  'SO-20260928-001', 1, 1,  1198.00, DATE_SUB(CURDATE(), INTERVAL 50 DAY), '月结 30 天', 'COMPLETED', 4, 3, '苹果补货', DATE_SUB(NOW(), INTERVAL 52 DAY)),
(2,  'SO-20261005-002', 1, 1,  1497.50, DATE_SUB(CURDATE(), INTERVAL 43 DAY), '月结 30 天', 'COMPLETED', 4, 3, '苹果周配',   DATE_SUB(NOW(), INTERVAL 45 DAY)),
(3,  'SO-20261020-003', 2, 2,   898.50, DATE_SUB(CURDATE(), INTERVAL 28 DAY), '月结 30 天', 'COMPLETED', 4, 3, '苹果团购',   DATE_SUB(NOW(), INTERVAL 30 DAY)),
(4,  'SO-20261104-004', 1, 1,  1797.00, DATE_SUB(CURDATE(), INTERVAL 13 DAY), '月结 30 天', 'COMPLETED', 4, 3, '苹果周配',   DATE_SUB(NOW(), INTERVAL 15 DAY)),
(5,  'SO-20261113-005', 3, NULL, 1198.00, DATE_SUB(CURDATE(), INTERVAL 4 DAY),  '货到付款',   'COMPLETED', 4, 3, '苹果临时补货', DATE_SUB(NOW(), INTERVAL 6 DAY)),
(6,  'SO-20260920-006', 2, 2, 25995.00, DATE_SUB(CURDATE(), INTERVAL 58 DAY), '月结 30 天', 'COMPLETED', 4, 3, '笔记本 5 台', DATE_SUB(NOW(), INTERVAL 60 DAY)),
(7,  'SO-20261015-007', 1, 1, 20796.00, DATE_SUB(CURDATE(), INTERVAL 33 DAY), '月结 30 天', 'COMPLETED', 4, 3, '笔记本 4 台', DATE_SUB(NOW(), INTERVAL 35 DAY)),
(8,  'SO-20261109-008', 4, NULL, 15597.00, DATE_SUB(CURDATE(), INTERVAL 8 DAY), '月结 30 天', 'COMPLETED', 4, 3, '笔记本 3 台', DATE_SUB(NOW(), INTERVAL 10 DAY)),
(9,  'SO-20260821-009', 2, 2,  7960.00, DATE_SUB(CURDATE(), INTERVAL 88 DAY), '月结 30 天', 'COMPLETED', 4, 3, '耳机 40 个', DATE_SUB(NOW(), INTERVAL 90 DAY)),
(10, 'SO-20260925-010', 3, NULL, 4975.00, DATE_SUB(CURDATE(), INTERVAL 53 DAY), '货到付款',   'COMPLETED', 4, 3, '耳机 25 个', DATE_SUB(NOW(), INTERVAL 55 DAY)),
(11, 'SO-20261030-011', 1, 1,  2985.00, DATE_SUB(CURDATE(), INTERVAL 18 DAY), '月结 30 天', 'COMPLETED', 4, 3, '耳机 15 个', DATE_SUB(NOW(), INTERVAL 20 DAY)),
(12, 'SO-20260920-012', 1, 1,  1800.00, DATE_SUB(CURDATE(), INTERVAL 58 DAY), '月结 30 天', 'COMPLETED', 4, 3, '饮用水 50 箱（临期促销）', DATE_SUB(NOW(), INTERVAL 60 DAY)),
(13, 'SO-20261020-013', 3, NULL, 1440.00, DATE_SUB(CURDATE(), INTERVAL 28 DAY), '货到付款',   'COMPLETED', 4, 3, '饮用水 40 箱（临期促销）', DATE_SUB(NOW(), INTERVAL 30 DAY)),
(14, 'SO-20261111-014', 4, NULL,  720.00, DATE_SUB(CURDATE(), INTERVAL 6 DAY),  '月结 30 天', 'COMPLETED', 4, 3, '饮用水 20 箱', DATE_SUB(NOW(), INTERVAL 8 DAY)),
(15, 'SO-20260712-015', 1, 1,  3900.00, DATE_SUB(CURDATE(), INTERVAL 118 DAY), '月结 30 天', 'COMPLETED', 4, 3, '抽纸 60 箱', DATE_SUB(NOW(), INTERVAL 120 DAY)),
(16, 'SO-20260911-016', 2, 2,  3900.00, DATE_SUB(CURDATE(), INTERVAL 58 DAY),  '月结 30 天', 'COMPLETED', 4, 3, '抽纸 60 箱', DATE_SUB(NOW(), INTERVAL 60 DAY)),
-- 进行中（占用库存锁定）
(17, 'SO-20261124-017', 1, 1,  1198.00, DATE_ADD(CURDATE(), INTERVAL 3 DAY),  '月结 30 天', 'PREPARING', 4, 3, '备货中，已锁定苹果 20kg', DATE_SUB(NOW(), INTERVAL 1 DAY)),
(18, 'SO-20261123-018', 2, 2,  3960.00, DATE_ADD(CURDATE(), INTERVAL 2 DAY),  '月结 30 天', 'SHIPPED',   4, 3, '已发货，物流单号 SF1234567890', DATE_SUB(NOW(), INTERVAL 2 DAY)),
(19, 'SO-20261122-019', 3, NULL,  630.00, DATE_ADD(CURDATE(), INTERVAL 1 DAY), '货到付款',   'PENDING_SIGN', 4, 3, '已送达，等待签收', DATE_SUB(NOW(), INTERVAL 3 DAY)),
(20, 'SO-20261121-020', 4, NULL, 10794.00, DATE_ADD(CURDATE(), INTERVAL 4 DAY), '月结 30 天', 'ACCEPTED',  4, 3, '客户已接受报价，待生成合同', DATE_SUB(NOW(), INTERVAL 4 DAY)),
(21, 'SO-20261124-021', 1, 1, 51990.00, DATE_ADD(CURDATE(), INTERVAL 7 DAY),  '月结 30 天', 'QUOTATION_REQUEST', 4, 3, '客户询价：笔记本 10 台，待销售报价', DATE_SUB(NOW(), INTERVAL 1 DAY)),
(22, 'SO-20261124-022', 2, 2,  7580.00, DATE_ADD(CURDATE(), INTERVAL 5 DAY),  '月结 30 天', 'PENDING_ACCEPT', 4, 3, '已报价，等待客户确认', DATE_SUB(NOW(), INTERVAL 1 DAY)),
(23, 'SO-20261120-023', 4, NULL, 4995.00, DATE_ADD(CURDATE(), INTERVAL 6 DAY), '月结 30 天', 'SIGNED',    4, 3, '客户已签收', DATE_SUB(NOW(), INTERVAL 5 DAY)),
(24, 'SO-20261119-024', 3, NULL, 1560.00, DATE_SUB(CURDATE(), INTERVAL 2 DAY), '货到付款',   'CANCELLED', 4, 3, '客户取消，改订其他规格', DATE_SUB(NOW(), INTERVAL 6 DAY));

-- ---------- 销售明细 ----------
INSERT INTO sales_order_item (sales_order_id, sku_id, quantity, unit_price, subtotal, remark) VALUES
(1,  1,  20.00,   59.90,  1198.00, '红富士 5kg 礼盒'),
(2,  1,  25.00,   59.90,  1497.50, '红富士 5kg 礼盒'),
(3,  1,  15.00,   59.90,   898.50, '红富士 5kg 礼盒'),
(4,  1,  30.00,   59.90,  1797.00, '红富士 5kg 礼盒'),
(5,  1,  20.00,   59.90,  1198.00, '红富士 5kg 礼盒'),
(6,  3,   5.00, 5199.00, 25995.00, '笔记本 14 寸'),
(7,  3,   4.00, 5199.00, 20796.00, '笔记本 14 寸'),
(8,  3,   3.00, 5199.00, 15597.00, '笔记本 14 寸'),
(9,  5,  40.00,  199.00,  7960.00, '蓝牙耳机入耳式'),
(10, 5,  25.00,  199.00,  4975.00, '蓝牙耳机入耳式'),
(11, 5,  15.00,  199.00,  2985.00, '蓝牙耳机入耳式'),
(12, 13, 50.00,   36.00,  1800.00, '瓶装水 550ml'),
(13, 13, 40.00,   36.00,  1440.00, '瓶装水 550ml'),
(14, 13, 20.00,   36.00,   720.00, '瓶装水 550ml'),
(15, 15, 60.00,   65.00,  3900.00, '抽纸 3 层'),
(16, 15, 60.00,   65.00,  3900.00, '抽纸 3 层'),
-- 进行中订单明细
(17, 1,  20.00,   59.90,  1198.00, '备货中'),
(18, 9,  40.00,   99.00,  3960.00, '已发货'),
(19, 14, 15.00,   42.00,   630.00, '待签收'),
(20, 12,  6.00, 1799.00, 10794.00, '已接受报价'),
(21, 3,  10.00, 5199.00, 51990.00, '待报价'),
(22, 8,  20.00,  379.00,  7580.00, '待客户确认'),
(23, 11,  5.00,  999.00,  4995.00, '已签收'),
(24, 16, 30.00,   52.00,  1560.00, '已取消');
