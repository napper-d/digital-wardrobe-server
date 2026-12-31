-- 旧 5 类字典升级到 10 品类 / 91 子类（可重复执行）
-- 适用：此前已按旧版 02-data.sql 初始化过的数据库；新库直接执行 02-data.sql 即可，本脚本不会改动数据。
-- 迁移规则：按旧子类名称映射到新品类/新子类（如 下装/半身裙 → 裙装/半身裙，下装/长裤 → 裤装/休闲裤），
-- 无法映射的旧子类归入“其他”；历史推荐快照的 item_label 按衣物现属性刷新为“颜色+子类”。
SET NAMES utf8mb4;

SET @legacy = (SELECT COUNT(*) FROM tag_option WHERE tag_id = 302 AND dimension = 2 AND parent_id = 3 AND value = '牛仔裤');

DROP TEMPORARY TABLE IF EXISTS tmp_tag_upgrade_map;
CREATE TEMPORARY TABLE tmp_tag_upgrade_map (
    old_value       VARCHAR(64) NOT NULL PRIMARY KEY,
    new_sub_id      INT         NOT NULL,
    new_category_id INT         NOT NULL
);
INSERT INTO tmp_tag_upgrade_map (old_value, new_sub_id, new_category_id) VALUES
('风衣', 105, 1), ('夹克', 107, 1), ('羽绒服', 101, 1), ('大衣', 104, 1), ('西装外套', 106, 1),
('衬衫', 203, 2), ('T恤', 201, 2), ('卫衣', 207, 2), ('毛衣', 204, 2), ('针织衫', 205, 2), ('背心', 209, 2),
('直筒牛仔裤', 301, 3), ('牛仔裤', 301, 3), ('长裤', 304, 3), ('休闲裤', 304, 3), ('西裤', 305, 3),
('短裤', 312, 3), ('阔腿裤', 308, 3),
('半身裙', 601, 6),
('板鞋', 404, 4), ('运动鞋', 401, 4), ('皮鞋', 405, 4), ('靴子', 411, 4), ('凉鞋', 409, 4), ('帆布鞋', 403, 4),
('帽子', 503, 5), ('围巾', 501, 5), ('腰带', 507, 5);

-- 1. 先按旧子类名称计算每件衣物的新标签（先落临时表，避免新旧 tag_id 相同造成串行）
DROP TEMPORARY TABLE IF EXISTS tmp_item_upgrade;
CREATE TEMPORARY TABLE tmp_item_upgrade (
    item_id         INT NOT NULL PRIMARY KEY,
    new_sub_id      INT NOT NULL,
    new_category_id INT NOT NULL
);
INSERT INTO tmp_item_upgrade (item_id, new_sub_id, new_category_id)
SELECT ci.item_id,
       COALESCE(m.new_sub_id, 1001),
       COALESCE(m.new_category_id, 10)
FROM clothing_item ci
    JOIN tag_option oldsub ON ci.subcategory = oldsub.tag_id AND oldsub.dimension = 2
    LEFT JOIN tmp_tag_upgrade_map m ON m.old_value = oldsub.value
WHERE @legacy > 0;

UPDATE clothing_item ci
    JOIN tmp_item_upgrade u ON ci.item_id = u.item_id
SET ci.subcategory = u.new_sub_id,
    ci.category = u.new_category_id
WHERE @legacy > 0;

-- 2. 删除旧子类字典
DELETE FROM tag_option WHERE dimension = 2 AND @legacy > 0;

-- 3. 搭配成员部位：下装 → 裤装
UPDATE outfit_item SET slot = '裤装' WHERE slot = '下装' AND @legacy > 0;

-- 4. 品类字典
INSERT INTO tag_option (tag_id, dimension, parent_id, value) VALUES
(1, 1, NULL, '外套'),
(2, 1, NULL, '上装'),
(3, 1, NULL, '裤装'),
(4, 1, NULL, '鞋履'),
(5, 1, NULL, '配饰'),
(6, 1, NULL, '裙装'),
(7, 1, NULL, '连体装'),
(8, 1, NULL, '套装与专用服装'),
(9, 1, NULL, '家居服'),
(10, 1, NULL, '其他')
ON DUPLICATE KEY UPDATE dimension = VALUES(dimension), parent_id = VALUES(parent_id), value = VALUES(value);

-- 5. 子类字典（10 组共 91 条）
INSERT INTO tag_option (tag_id, dimension, parent_id, value) VALUES
(101, 2, 1, '羽绒服'), (102, 2, 1, '棉服'), (103, 2, 1, '保暖外套'), (104, 2, 1, '呢大衣'), (105, 2, 1, '风衣'),
(106, 2, 1, '西装外套'), (107, 2, 1, '夹克'), (108, 2, 1, '牛仔外套'), (109, 2, 1, '皮衣'), (110, 2, 1, '棒球服'),
(111, 2, 1, '飞行夹克'), (112, 2, 1, '冲锋衣'), (113, 2, 1, '防晒衣'), (114, 2, 1, '抓绒外套'), (115, 2, 1, '马甲'),
(116, 2, 1, '羽绒马甲'), (117, 2, 1, '运动外套'), (118, 2, 1, '雨衣'),
(201, 2, 2, 'T恤'), (202, 2, 2, 'Polo衫'), (203, 2, 2, '衬衣'), (204, 2, 2, '毛衣'), (205, 2, 2, '针织衫'),
(206, 2, 2, '针织开衫'), (207, 2, 2, '卫衣'), (208, 2, 2, '连帽卫衣'), (209, 2, 2, '背心'), (210, 2, 2, '吊带衫'),
(211, 2, 2, '打底衫'), (212, 2, 2, '雪纺衫'),
(301, 2, 3, '牛仔裤'), (302, 2, 3, '运动裤'), (303, 2, 3, '卫裤'), (304, 2, 3, '休闲裤'), (305, 2, 3, '西裤'),
(306, 2, 3, '工装裤'), (307, 2, 3, '束脚裤'), (308, 2, 3, '阔腿裤'), (309, 2, 3, '打底裤'), (310, 2, 3, '瑜伽裤'),
(311, 2, 3, '骑行裤'), (312, 2, 3, '短裤'), (313, 2, 3, '牛仔短裤'), (314, 2, 3, '运动短裤'), (315, 2, 3, '西装短裤'),
(316, 2, 3, '背带裤'),
(401, 2, 4, '运动鞋'), (402, 2, 4, '跑鞋'), (403, 2, 4, '帆布鞋'), (404, 2, 4, '板鞋'), (405, 2, 4, '皮鞋'),
(406, 2, 4, '乐福鞋'), (407, 2, 4, '高跟鞋'), (408, 2, 4, '平底鞋'), (409, 2, 4, '凉鞋'), (410, 2, 4, '拖鞋'),
(411, 2, 4, '短靴'), (412, 2, 4, '长靴'), (413, 2, 4, '雪地靴'),
(501, 2, 5, '围巾'), (502, 2, 5, '丝巾'), (503, 2, 5, '帽子'), (504, 2, 5, '手套'), (505, 2, 5, '袜子'),
(506, 2, 5, '领带'), (507, 2, 5, '腰带'),
(601, 2, 6, '半身裙'), (602, 2, 6, '百褶裙'), (603, 2, 6, '牛仔裙'), (604, 2, 6, 'A字裙'), (605, 2, 6, '长裙'),
(606, 2, 6, '短裙'),
(701, 2, 7, '连衣裙'), (702, 2, 7, '针织连衣裙'), (703, 2, 7, '衬衣裙'), (704, 2, 7, '吊带连衣裙'), (705, 2, 7, '背带裙'),
(706, 2, 7, '连体裤'), (707, 2, 7, '连体短裤'),
(801, 2, 8, '西装套装'), (802, 2, 8, '运动套装'), (803, 2, 8, '休闲套装'), (804, 2, 8, '旗袍'), (805, 2, 8, '汉服'),
(806, 2, 8, '礼服'),
(901, 2, 9, '保暖内衣'), (902, 2, 9, '秋衣'), (903, 2, 9, '秋裤'), (904, 2, 9, '睡衣'), (905, 2, 9, '家居服'),
(1001, 2, 10, '其他')
ON DUPLICATE KEY UPDATE dimension = VALUES(dimension), parent_id = VALUES(parent_id), value = VALUES(value);

-- 6. 历史推荐快照的名称按衣物当前属性刷新（颜色+子类）
UPDATE recommendation_item ri
    JOIN clothing_item ci ON ri.item_id = ci.item_id
    JOIN tag_option col ON ci.primary_color = col.tag_id AND col.dimension = 3
    JOIN tag_option sub ON ci.subcategory = sub.tag_id AND sub.dimension = 2
SET ri.item_label = CONCAT(col.value, sub.value)
WHERE @legacy > 0;

DROP TEMPORARY TABLE IF EXISTS tmp_tag_upgrade_map;
DROP TEMPORARY TABLE IF EXISTS tmp_item_upgrade;
