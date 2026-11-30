-- =============================================================
-- 测试种子数据 2/4：仓库、批次、库存、库存流水
-- 刻意覆盖四类分析场景：
--   1. 低库存（available_quantity < min_quantity）→ 触发库存预警
--   2. 临期批次（expiry_date 在 30 天内）→ 触发临期预警
--   3. 呆滞库存（有库存、近 90 天无出库）→ 触发呆滞预警
--   4. 正常库存（用于对照）
-- 约束保证：quantity = locked_quantity + available_quantity
-- =============================================================

USE inventory_db;

-- ---------- 仓库 ----------
INSERT INTO warehouse (id, warehouse_name, warehouse_code, address, contact_person, contact_phone, is_enabled) VALUES
(1, '华东中心仓', 'WH-EAST-01',  '上海市青浦区华新镇物流园 A3 库', '张海涛', '13700137001', 1),
(2, '华北区域仓', 'WH-NORTH-01', '北京市大兴区亦庄物流基地 B2 库', '刘建国', '13700137002', 1),
(3, '华南区域仓', 'WH-SOUTH-01', '广州市白云区石井大道 66 号',    '黄志明', '13700137003', 1),
(4, '西南区域仓', 'WH-WEST-01',  '成都市双流区物流大道 18 号',    '杨帆',   '13700137004', 1);

-- ---------- 批次 ----------
-- 生鲜（苹果）保质期短，存在临期批次；数码/快消保质期长
INSERT INTO inventory_batch (id, sku_id, batch_no, production_date, shelf_life_days, expiry_date, purchase_date, purchase_unit_price, remark) VALUES
(1,  1,  'B-APL-20260925', DATE_SUB(CURDATE(), INTERVAL 60 DAY), 75,  DATE_ADD(CURDATE(), INTERVAL 15 DAY), DATE_SUB(CURDATE(), INTERVAL 58 DAY), 34.00, '早期批次，临近保质期'),
(2,  1,  'B-APL-20261101', DATE_SUB(CURDATE(), INTERVAL 24 DAY), 75,  DATE_ADD(CURDATE(), INTERVAL 51 DAY), DATE_SUB(CURDATE(), INTERVAL 22 DAY), 35.00, '正常批次'),
(3,  2,  'B-NB-20260801',  DATE_SUB(CURDATE(), INTERVAL 116 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 979 DAY), DATE_SUB(CURDATE(), INTERVAL 114 DAY), 63.00, '正常批次'),
(4,  3,  'B-NB14-20260901', DATE_SUB(CURDATE(), INTERVAL 85 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 1010 DAY), DATE_SUB(CURDATE(), INTERVAL 83 DAY), 3780.00, '正常批次'),
(5,  4,  'B-NB16-20260915', DATE_SUB(CURDATE(), INTERVAL 71 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 1024 DAY), DATE_SUB(CURDATE(), INTERVAL 69 DAY), 6480.00, '正常批次'),
(6,  5,  'B-EAR-20260701', DATE_SUB(CURDATE(), INTERVAL 147 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 948 DAY), DATE_SUB(CURDATE(), INTERVAL 145 DAY), 88.00, '正常批次'),
(7,  6,  'B-EARO-20260810', DATE_SUB(CURDATE(), INTERVAL 107 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 988 DAY), DATE_SUB(CURDATE(), INTERVAL 105 DAY), 258.00, '正常批次'),
(8,  7,  'B-KB-20260610', DATE_SUB(CURDATE(), INTERVAL 168 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 927 DAY), DATE_SUB(CURDATE(), INTERVAL 166 DAY), 178.00, '呆滞批次：入库后无出库'),
(9,  8,  'B-KB2-20260920', DATE_SUB(CURDATE(), INTERVAL 66 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 1029 DAY), DATE_SUB(CURDATE(), INTERVAL 64 DAY), 208.00, '正常批次'),
(10, 9,  'B-MS-20260815', DATE_SUB(CURDATE(), INTERVAL 102 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 993 DAY), DATE_SUB(CURDATE(), INTERVAL 100 DAY), 44.00, '正常批次'),
(11, 10, 'B-MS2-20260905', DATE_SUB(CURDATE(), INTERVAL 81 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 1014 DAY), DATE_SUB(CURDATE(), INTERVAL 79 DAY), 128.00, '正常批次'),
(12, 11, 'B-MON24-20260715', DATE_SUB(CURDATE(), INTERVAL 133 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 962 DAY), DATE_SUB(CURDATE(), INTERVAL 131 DAY), 615.00, '正常批次'),
(13, 12, 'B-MON27-20260825', DATE_SUB(CURDATE(), INTERVAL 92 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 1003 DAY), DATE_SUB(CURDATE(), INTERVAL 90 DAY), 1140.00, '正常批次'),
(14, 13, 'B-WTR-20260110', DATE_SUB(CURDATE(), INTERVAL 319 DAY), 365, DATE_ADD(CURDATE(), INTERVAL 46 DAY), DATE_SUB(CURDATE(), INTERVAL 317 DAY), 21.50, '次新批次'),
(15, 13, 'B-WTR-20260820', DATE_SUB(CURDATE(), INTERVAL 97 DAY), 365, DATE_ADD(CURDATE(), INTERVAL 268 DAY), DATE_SUB(CURDATE(), INTERVAL 95 DAY), 22.00, '正常批次'),
(16, 14, 'B-WTR15-20260910', DATE_SUB(CURDATE(), INTERVAL 76 DAY), 365, DATE_ADD(CURDATE(), INTERVAL 289 DAY), DATE_SUB(CURDATE(), INTERVAL 74 DAY), 25.50, '正常批次'),
(17, 15, 'B-TIS-20260601', DATE_SUB(CURDATE(), INTERVAL 177 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 918 DAY), DATE_SUB(CURDATE(), INTERVAL 175 DAY), 37.50, '正常批次'),
(18, 16, 'B-TIS2-20260901', DATE_SUB(CURDATE(), INTERVAL 85 DAY), 1095, DATE_ADD(CURDATE(), INTERVAL 1010 DAY), DATE_SUB(CURDATE(), INTERVAL 83 DAY), 29.50, '正常批次'),
(19, 1,  'B-APL-20261115', DATE_SUB(CURDATE(), INTERVAL 10 DAY), 75,  DATE_ADD(CURDATE(), INTERVAL 65 DAY), DATE_SUB(CURDATE(), INTERVAL 8 DAY), 35.50, '新到批次');

-- ---------- 库存 ----------
-- quantity 恒等于 locked_quantity + available_quantity
INSERT INTO warehouse_inventory (id, warehouse_id, sku_id, batch_id, quantity, locked_quantity, available_quantity, min_quantity, max_quantity) VALUES
-- 华东中心仓
(1,  1, 1,  1,  200.00, 20.00, 180.00, 50.00,  500.00),
(2,  1, 1,  2,  150.00,  0.00, 150.00, 50.00,  500.00),
(3,  1, 3,  4,    8.00,  3.00,   5.00, 10.00,   50.00),  -- 低库存
(4,  1, 5,  6,  320.00, 30.00, 290.00, 100.00, 800.00),
(5,  1, 7,  8,  260.00,  0.00, 260.00, 40.00,  300.00),  -- 呆滞（90 天无出库）
(6,  1, 13, 14,  90.00, 10.00,  80.00, 100.00, 600.00),  -- 低库存 + 批次临期
(7,  1, 15, 17, 480.00, 60.00, 420.00, 200.00, 1200.00),
-- 华北区域仓
(8,  2, 2,  3,  120.00, 15.00, 105.00, 40.00,  400.00),
(9,  2, 3,  4,    4.00,  2.00,   2.00, 10.00,   50.00),  -- 低库存
(10, 2, 6,  7,   95.00,  5.00,  90.00, 30.00,  200.00),
(11, 2, 9,  10, 600.00, 40.00, 560.00, 150.00, 1000.00),
(12, 2, 13, 15, 240.00, 20.00, 220.00, 100.00, 600.00),
(13, 2, 16, 18, 300.00, 25.00, 275.00, 100.00, 800.00),
-- 华南区域仓
(14, 3, 1,  19, 180.00, 10.00, 170.00, 50.00,  500.00),
(15, 3, 4,  5,   45.00,  8.00,  37.00, 15.00,  100.00),
(16, 3, 8,  9,   70.00,  5.00,  65.00, 20.00,  150.00),
(17, 3, 10, 11, 130.00, 12.00, 118.00, 30.00,  200.00),
(18, 3, 14, 16, 260.00, 15.00, 245.00, 80.00,  500.00),
-- 西南区域仓
(19, 4, 11, 12,  55.00,  5.00,  50.00, 20.00,  150.00),
(20, 4, 12, 13,  28.00,  6.00,  22.00, 10.00,   80.00),
(21, 4, 15, 17, 160.00, 10.00, 150.00, 200.00, 600.00),  -- 低库存
(22, 4, 5,  6,   90.00,  0.00,  90.00, 100.00, 800.00);  -- 低库存

-- ---------- 库存流水 ----------
-- 用于让 AI 分析近期销量、动销率、呆滞判断
INSERT INTO inventory_log (warehouse_id, sku_id, batch_id, change_type, change_quantity, before_quantity, after_quantity, reference_type, reference_id, remark, create_time) VALUES
-- 采购入库
(1, 1,  1,  'PURCHASE_IN',  260.00,   0.00, 260.00, 'PURCHASE_ORDER', 1, '采购验收入库', DATE_SUB(NOW(), INTERVAL 58 DAY)),
(1, 1,  2,  'PURCHASE_IN',  200.00,   0.00, 200.00, 'PURCHASE_ORDER', 2, '采购验收入库', DATE_SUB(NOW(), INTERVAL 22 DAY)),
(1, 3,  4,  'PURCHASE_IN',   20.00,   0.00,  20.00, 'PURCHASE_ORDER', 3, '采购验收入库', DATE_SUB(NOW(), INTERVAL 83 DAY)),
(1, 5,  6,  'PURCHASE_IN',  400.00,   0.00, 400.00, 'PURCHASE_ORDER', 4, '采购验收入库', DATE_SUB(NOW(), INTERVAL 145 DAY)),
(1, 7,  8,  'PURCHASE_IN',  260.00,   0.00, 260.00, 'PURCHASE_ORDER', 5, '采购验收入库', DATE_SUB(NOW(), INTERVAL 166 DAY)),
(1, 13, 14, 'PURCHASE_IN',  200.00,   0.00, 200.00, 'PURCHASE_ORDER', 6, '采购验收入库', DATE_SUB(NOW(), INTERVAL 317 DAY)),
(1, 15, 17, 'PURCHASE_IN',  600.00,   0.00, 600.00, 'PURCHASE_ORDER', 7, '采购验收入库', DATE_SUB(NOW(), INTERVAL 175 DAY)),
-- 苹果（生鲜）近 60 天持续出库
(1, 1, 1, 'SALES_OUT',      -20.00, 260.00, 240.00, 'SALES_ORDER', 1, '销售出库', DATE_SUB(NOW(), INTERVAL 52 DAY)),
(1, 1, 1, 'SALES_OUT',      -25.00, 240.00, 215.00, 'SALES_ORDER', 2, '销售出库', DATE_SUB(NOW(), INTERVAL 45 DAY)),
(1, 1, 1, 'SALES_OUT',      -15.00, 215.00, 200.00, 'SALES_ORDER', 3, '销售出库', DATE_SUB(NOW(), INTERVAL 30 DAY)),
(1, 1, 2, 'SALES_OUT',      -30.00, 200.00, 170.00, 'SALES_ORDER', 4, '销售出库', DATE_SUB(NOW(), INTERVAL 15 DAY)),
(1, 1, 2, 'SALES_OUT',      -20.00, 170.00, 150.00, 'SALES_ORDER', 5, '销售出库', DATE_SUB(NOW(), INTERVAL 6 DAY)),
-- 笔记本（低库存商品，出库快）
(1, 3, 4, 'SALES_OUT',       -5.00,  20.00,  15.00, 'SALES_ORDER', 6, '销售出库', DATE_SUB(NOW(), INTERVAL 60 DAY)),
(1, 3, 4, 'SALES_OUT',       -4.00,  15.00,  11.00, 'SALES_ORDER', 7, '销售出库', DATE_SUB(NOW(), INTERVAL 35 DAY)),
(1, 3, 4, 'SALES_OUT',       -3.00,  11.00,   8.00, 'SALES_ORDER', 8, '销售出库', DATE_SUB(NOW(), INTERVAL 10 DAY)),
-- 耳机（正常动销）
(1, 5, 6, 'SALES_OUT',      -40.00, 400.00, 360.00, 'SALES_ORDER', 9,  '销售出库', DATE_SUB(NOW(), INTERVAL 90 DAY)),
(1, 5, 6, 'SALES_OUT',      -25.00, 360.00, 335.00, 'SALES_ORDER', 10, '销售出库', DATE_SUB(NOW(), INTERVAL 55 DAY)),
(1, 5, 6, 'SALES_OUT',      -15.00, 335.00, 320.00, 'SALES_ORDER', 11, '销售出库', DATE_SUB(NOW(), INTERVAL 20 DAY)),
-- 饮用水（批次 14 临近保质期，近期加速出库）
(1, 13, 14, 'SALES_OUT',    -50.00, 200.00, 150.00, 'SALES_ORDER', 12, '销售出库（临期促销）', DATE_SUB(NOW(), INTERVAL 60 DAY)),
(1, 13, 14, 'SALES_OUT',    -40.00, 150.00, 110.00, 'SALES_ORDER', 13, '销售出库（临期促销）', DATE_SUB(NOW(), INTERVAL 30 DAY)),
(1, 13, 14, 'SALES_OUT',    -20.00, 110.00,  90.00, 'SALES_ORDER', 14, '销售出库', DATE_SUB(NOW(), INTERVAL 8 DAY)),
-- 抽纸（稳定动销）
(1, 15, 17, 'SALES_OUT',    -60.00, 600.00, 540.00, 'SALES_ORDER', 15, '销售出库', DATE_SUB(NOW(), INTERVAL 120 DAY)),
(1, 15, 17, 'SALES_OUT',    -60.00, 540.00, 480.00, 'SALES_ORDER', 16, '销售出库', DATE_SUB(NOW(), INTERVAL 60 DAY)),
-- 华北仓出库
(2, 2,  3,  'SALES_OUT',    -30.00, 150.00, 120.00, 'SALES_ORDER', 17, '销售出库', DATE_SUB(NOW(), INTERVAL 40 DAY)),
(2, 3,  4,  'SALES_OUT',     -2.00,   6.00,   4.00, 'SALES_ORDER', 18, '销售出库', DATE_SUB(NOW(), INTERVAL 18 DAY)),
(2, 9,  10, 'SALES_OUT',   -100.00, 700.00, 600.00, 'SALES_ORDER', 19, '销售出库', DATE_SUB(NOW(), INTERVAL 75 DAY)),
(2, 13, 15, 'SALES_OUT',    -60.00, 300.00, 240.00, 'SALES_ORDER', 20, '销售出库', DATE_SUB(NOW(), INTERVAL 35 DAY)),
(2, 16, 18, 'SALES_OUT',    -80.00, 380.00, 300.00, 'SALES_ORDER', 21, '销售出库', DATE_SUB(NOW(), INTERVAL 50 DAY)),
-- 华南仓出库
(3, 1,  19, 'SALES_OUT',    -60.00, 240.00, 180.00, 'SALES_ORDER', 22, '销售出库', DATE_SUB(NOW(), INTERVAL 25 DAY)),
(3, 4,  5,  'SALES_OUT',     -8.00,  53.00,  45.00, 'SALES_ORDER', 23, '销售出库', DATE_SUB(NOW(), INTERVAL 30 DAY)),
(3, 8,  9,  'SALES_OUT',    -20.00,  90.00,  70.00, 'SALES_ORDER', 24, '销售出库', DATE_SUB(NOW(), INTERVAL 45 DAY)),
(3, 10, 11, 'SALES_OUT',    -30.00, 160.00, 130.00, 'SALES_ORDER', 25, '销售出库', DATE_SUB(NOW(), INTERVAL 65 DAY)),
(3, 14, 16, 'SALES_OUT',    -40.00, 300.00, 260.00, 'SALES_ORDER', 26, '销售出库', DATE_SUB(NOW(), INTERVAL 40 DAY)),
-- 西南仓出库
(4, 11, 12, 'SALES_OUT',    -15.00,  70.00,  55.00, 'SALES_ORDER', 27, '销售出库', DATE_SUB(NOW(), INTERVAL 55 DAY)),
(4, 12, 13, 'SALES_OUT',     -8.00,  36.00,  28.00, 'SALES_ORDER', 28, '销售出库', DATE_SUB(NOW(), INTERVAL 28 DAY)),
(4, 5,  6,  'SALES_OUT',    -15.00, 105.00,  90.00, 'SALES_ORDER', 29, '销售出库', DATE_SUB(NOW(), INTERVAL 22 DAY));
