-- 可选的本地演示数据。先完成建表，只在没有这套演示数据的库中导入一次。
-- 包含使用测试密码的示例账号；不要导入生产或共享环境。
SET NAMES utf8mb4;
START TRANSACTION;

-- =============================================================
-- 测试种子数据 1/4：身份 + 商品目录
-- 说明：仅用于本地开发/演示环境。密码为测试密码 123456。
-- 生成方式：Spring Security BCryptPasswordEncoder(10)
-- =============================================================

USE identity_db;

-- ---------- 商户（客户方）----------
INSERT INTO merchant (id, merchant_name, contact_person, contact_phone, contact_address, region, cooperation_level, receivable_balance, remark) VALUES
(1, '星辰便利连锁', '王磊', '13800138001', '上海市浦东新区张江路 88 号', '华东', 3, 125600.00, '战略客户，月均采购额 30 万以上'),
(2, '云海办公用品有限公司', '李晓芸', '13800138002', '北京市朝阳区望京 SOHO T2', '华北', 2, 48300.00, '办公设备类主要客户'),
(3, '优选生活超市', '陈国强', '13800138003', '广州市天河区体育西路 12 号', '华南', 2, 23600.00, '快消品为主'),
(4, '蓉城数码体验店', '赵敏', '13800138004', '成都市武侯区天府大道 666 号', '西南', 1, 8700.00, '新客户，2026 年 9 月开始合作');

-- ---------- 系统用户 ----------
-- 密码统一为 123456（BCrypt 强 10），仅测试环境使用
INSERT INTO sys_user (id, username, password, real_name, phone, role_id, merchant_id, is_enabled) VALUES
(1, 'admin',      '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', '系统管理员', '13900139001', 1, NULL, 1),
(2, 'purchase01', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', '周采购',    '13900139002', 2, NULL, 1),
(3, 'sales01',    '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', '孙销售',    '13900139003', 3, NULL, 1),
(4, 'merchant01', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', '王磊',      '13800138001', 4, 1,    1);

USE catalog_db;

-- ---------- 商品（8 个，覆盖生鲜 / 数码 / 外设 / 快消）----------
INSERT INTO product (id, product_name, unit, description, is_enabled) VALUES
(1, '红富士苹果',   'kg', '山东烟台产地直采，冷链运输', 1),
(2, '笔记本电脑',   '台', '商务办公笔记本，含两年上门保修', 1),
(3, '蓝牙耳机',     '个', '主动降噪，支持多设备切换', 1),
(4, '机械键盘',     '个', '热插拔轴体，全键无冲', 1),
(5, '无线鼠标',     '个', '2.4G + 蓝牙双模，静音按键', 1),
(6, '显示器',       '台', 'IPS 面板，低蓝光不闪屏', 1),
(7, '瓶装饮用水',   '箱', '整箱批发，保质期 12 个月', 1),
(8, '抽纸',         '箱', '整箱批发，家庭办公通用', 1);

-- ---------- SKU（16 个）----------
INSERT INTO product_sku (id, product_id, sku_code, sku_name, spec, purchase_price, sales_price, is_enabled) VALUES
(1,  1, 'SKU-APL-5KG',   '红富士苹果 5kg 礼盒装', '5kg/箱',        35.00,   59.90,  1),
(2,  1, 'SKU-APL-10KG',  '红富士苹果 10kg 箱装',  '10kg/箱',       62.00,   99.90,  1),
(3,  2, 'SKU-NB-14I5',   '笔记本电脑 14 寸 i5',   'i5-13500H/16G/512G', 3800.00, 5199.00, 1),
(4,  2, 'SKU-NB-16I7',   '笔记本电脑 16 寸 i7',   'i7-13700H/32G/1T',   6500.00, 8999.00, 1),
(5,  3, 'SKU-EAR-IN',    '蓝牙耳机 入耳式',       '入耳式/降噪',   89.00,   199.00, 1),
(6,  3, 'SKU-EAR-OVER',  '蓝牙耳机 头戴式',       '头戴式/降噪',   260.00,  499.00, 1),
(7,  4, 'SKU-KB-BLUE',   '机械键盘 青轴',         '87 键/青轴',    180.00,  329.00, 1),
(8,  4, 'SKU-KB-RED',    '机械键盘 红轴',         '104 键/红轴',   210.00,  379.00, 1),
(9,  5, 'SKU-MS-QUIET',  '无线鼠标 静音版',       '静音/双模',     45.00,   99.00,  1),
(10, 5, 'SKU-MS-GAME',   '无线鼠标 电竞版',       '电竞/高精度',   130.00,  269.00, 1),
(11, 6, 'SKU-MON-24',    '显示器 24 寸 1080P',    '24 寸/1080P/75Hz', 620.00, 999.00, 1),
(12, 6, 'SKU-MON-27',    '显示器 27 寸 2K',       '27 寸/2K/165Hz', 1150.00, 1799.00, 1),
(13, 7, 'SKU-WTR-550',   '瓶装水 550ml×24',       '550ml×24 瓶',   22.00,   36.00,  1),
(14, 7, 'SKU-WTR-1500',  '瓶装水 1.5L×12',        '1.5L×12 瓶',    26.00,   42.00,  1),
(15, 8, 'SKU-TIS-3L',    '抽纸 3 层 100 抽×24',   '3 层/100 抽/24 包', 38.00, 65.00,  1),
(16, 8, 'SKU-TIS-4L',    '抽纸 4 层 120 抽×12',   '4 层/120 抽/12 包', 30.00, 52.00,  1);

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

COMMIT;
