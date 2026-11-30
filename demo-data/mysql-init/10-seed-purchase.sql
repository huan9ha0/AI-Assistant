-- =============================================================
-- 测试种子数据 3/4：供应商、采购订单
-- 覆盖状态：COMPLETED（已入库）/ WAITING（在途）/ PARTIAL（部分入库）/ CANCELLED
-- 在途订单用于测试「补货建议」场景（低库存 + 在途采购）
-- 约束保证：total_amount = Σ subtotal；状态与 received/pending 数量一致
-- =============================================================

USE purchase_db;

-- ---------- 供应商 ----------
INSERT INTO supplier (id, supplier_name, contact_person, contact_phone, contact_address, cooperation_level, bank_name, bank_account, remark) VALUES
(1, '深圳华强电子有限公司', '陈志强', '13600136001', '深圳市福田区华强北路 1002 号', 3, '招商银行深圳分行', '755100123456789', '数码类核心供应商，账期 30 天'),
(2, '东莞精密制造有限公司', '刘伟',   '13600136002', '东莞市长安镇宵边工业区 18 栋', 2, '工商银行东莞分行', '769200234567890', '外设类供应商，账期 45 天'),
(3, '山东烟台果蔬合作社',   '孙德海', '13600136003', '山东省烟台市栖霞市果品批发市场', 2, '农业银行烟台分行', '535300345678901', '生鲜直采，需冷链，货到付款'),
(4, '农夫山泉供应链有限公司', '吴敏', '13600136004', '浙江省杭州市淳安县千岛湖镇', 3, '建设银行杭州分行', '330100456789012', '饮用水授权经销，账期 15 天'),
(5, '上海恒安日化贸易有限公司', '周丽', '13600136005', '上海市松江区九亭镇涞寅路 66 号', 1, '中国银行上海分行', '310100567890123', '纸品批发，账期 30 天');

-- ---------- 采购订单 ----------
INSERT INTO purchase_order (id, order_no, supplier_id, total_amount, order_status, delivery_date, create_user_id, remark, create_time) VALUES
-- 已完成（对应库存流水的 PURCHASE_IN）
(1,  'PO-20260925-001', 3,  8840.00, 'COMPLETED', DATE_SUB(CURDATE(), INTERVAL 58 DAY), 2, '苹果首批采购，已完成验收', DATE_SUB(NOW(), INTERVAL 60 DAY)),
(2,  'PO-20261101-002', 3,  7000.00, 'COMPLETED', DATE_SUB(CURDATE(), INTERVAL 22 DAY), 2, '苹果第二批，已完成验收',   DATE_SUB(NOW(), INTERVAL 24 DAY)),
(3,  'PO-20260901-003', 1, 75600.00, 'COMPLETED', DATE_SUB(CURDATE(), INTERVAL 83 DAY), 2, '笔记本补货，已完成验收',   DATE_SUB(NOW(), INTERVAL 85 DAY)),
(4,  'PO-20260701-004', 2, 35200.00, 'COMPLETED', DATE_SUB(CURDATE(), INTERVAL 145 DAY), 2, '耳机批量采购，已完成验收', DATE_SUB(NOW(), INTERVAL 147 DAY)),
(5,  'PO-20260610-005', 2, 46280.00, 'COMPLETED', DATE_SUB(CURDATE(), INTERVAL 166 DAY), 2, '机械键盘采购，已完成验收', DATE_SUB(NOW(), INTERVAL 168 DAY)),
(6,  'PO-20260110-006', 4,  4300.00, 'COMPLETED', DATE_SUB(CURDATE(), INTERVAL 317 DAY), 2, '饮用水采购，已完成验收',   DATE_SUB(NOW(), INTERVAL 319 DAY)),
(7,  'PO-20260601-007', 5, 22500.00, 'COMPLETED', DATE_SUB(CURDATE(), INTERVAL 175 DAY), 2, '抽纸采购，已完成验收',     DATE_SUB(NOW(), INTERVAL 177 DAY)),
-- 在途（WAITING）：用于补货分析，货未到但已在路上
(8,  'PO-20261118-008', 3, 10650.00, 'WAITING',   DATE_ADD(CURDATE(), INTERVAL 3 DAY),  2, '苹果紧急补货，冷链在途',     DATE_SUB(NOW(), INTERVAL 7 DAY)),
(9,  'PO-20261120-009', 1, 56700.00, 'WAITING',   DATE_ADD(CURDATE(), INTERVAL 8 DAY),  2, '笔记本补低库存，供应商备货中', DATE_SUB(NOW(), INTERVAL 5 DAY)),
(10, 'PO-20261115-010', 4, 11000.00, 'WAITING',   DATE_ADD(CURDATE(), INTERVAL 2 DAY),  2, '饮用水补货，运输在途',       DATE_SUB(NOW(), INTERVAL 10 DAY)),
-- 部分入库
(11, 'PO-20261110-011', 2, 17800.00, 'PARTIAL',   DATE_ADD(CURDATE(), INTERVAL 5 DAY),  2, '键盘补货，先到 60 个',       DATE_SUB(NOW(), INTERVAL 15 DAY)),
-- 已取消
(12, 'PO-20261105-012', 5,  5900.00, 'CANCELLED', DATE_ADD(CURDATE(), INTERVAL 1 DAY),  2, '供应商缺货，订单取消',       DATE_SUB(NOW(), INTERVAL 20 DAY));

-- ---------- 采购明细 ----------
INSERT INTO purchase_order_item (purchase_order_id, sku_id, quantity, unit_price, subtotal, received_quantity, pending_receipt_quantity, remark) VALUES
-- 已完成订单：全部收货
(1,  1,  260.00,   34.00,  8840.00, 260.00,   0.00, '红富士 5kg'),
(2,  1,  200.00,   35.00,  7000.00, 200.00,   0.00, '红富士 5kg'),
(3,  3,   20.00, 3780.00, 75600.00,  20.00,   0.00, '笔记本 14 寸'),
(4,  5,  400.00,   88.00, 35200.00, 400.00,   0.00, '蓝牙耳机入耳式'),
(5,  7,  260.00,  178.00, 46280.00, 260.00,   0.00, '机械键盘青轴'),
(6,  13, 200.00,   21.50,  4300.00, 200.00,   0.00, '瓶装水 550ml'),
(7,  15, 600.00,   37.50, 22500.00, 600.00,   0.00, '抽纸 3 层'),
-- 在途订单：pending = quantity
(8,  1,  300.00,   35.50, 10650.00,   0.00, 300.00, '苹果补货在途'),
(9,  3,   15.00, 3780.00, 56700.00,   0.00,  15.00, '笔记本补货在途'),
(10, 13, 500.00,   22.00, 11000.00,   0.00, 500.00, '饮用水补货在途'),
-- 部分入库：received 60 + pending 40 = 100
(11, 7,  100.00,  178.00, 17800.00,  60.00,  40.00, '键盘部分到货'),
-- 已取消：全部未收
(12, 16, 200.00,   29.50,  5900.00,   0.00,   0.00, '订单取消，不再收货');
