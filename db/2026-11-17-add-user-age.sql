-- 给 user 表加年龄字段，并把现有用户刷成 1-100 的随机值
--
-- 执行方式：IDEA 右侧 Database 面板（或 Navicat）连到 mybatis_pra 库，整段选中运行。
-- 注意：MySQL 不支持 ADD COLUMN IF NOT EXISTS，重复执行会报
--       Duplicate column name 'age'，那是正常的，说明已经加过了。

USE mybatis_pra;

ALTER TABLE `user` ADD COLUMN age INT NULL COMMENT '年龄(1-100)';

-- RAND() 在 UPDATE 里是逐行求值的，所以每个用户拿到不同的随机数
-- FLOOR(1 + RAND() * 100) 的结果范围正好是 1 ~ 100
UPDATE `user` SET age = FLOOR(1 + RAND() * 100);

-- 验证：应该看到每个用户的 age 各不相同，且都在 1-100 之间
SELECT user_id, user_name, age FROM `user`;
