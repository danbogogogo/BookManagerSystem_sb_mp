-- ============================================================
-- 图书管理系统 初始化脚本（MySQL 8.0）
--
-- 用法（任选一种）：
--   1. 命令行：mysql -uroot -p < db/init.sql
--   2. 图形工具（Navicat / DataGrip / SQLyog）：打开本文件全文执行
--
-- 注意：脚本会先 DROP 掉 book、user 两张表，只适合空环境或可丢弃的库。
-- ============================================================

CREATE DATABASE IF NOT EXISTS `mybatis_pra`
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;

USE `mybatis_pra`;

DROP TABLE IF EXISTS `book`;
DROP TABLE IF EXISTS `user`;

-- 用户表：role 决定前端展示与后端 @SaCheckRole，只有 admin 能改别人的角色
CREATE TABLE `user` (
    `user_id`    varchar(50)  NOT NULL,
    `user_name`  varchar(50)  DEFAULT NULL,
    `phone_num`  varchar(11)  DEFAULT NULL,
    `borrow_num` int          DEFAULT NULL,
    `password`   varchar(100) NOT NULL DEFAULT '' COMMENT '密码（暂时明文，仅练习项目）',
    `age`        int          DEFAULT NULL COMMENT '年龄(1-100)',
    `role`       varchar(20)  NOT NULL DEFAULT 'user' COMMENT '角色：admin 或 user',
    PRIMARY KEY (`user_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

-- 图书表：borrowed=0 在馆、1 已借出；借出时 user_id 记借阅人
CREATE TABLE `book` (
    `id`       varchar(50) NOT NULL,
    `name`     varchar(50) DEFAULT NULL,
    `author`   varchar(50) DEFAULT NULL,
    `variety`  varchar(50) DEFAULT NULL,
    `borrowed` tinyint     DEFAULT NULL,
    `user_id`  varchar(50) DEFAULT NULL,
    PRIMARY KEY (`id`),
    KEY `user_id` (`user_id`),
    CONSTRAINT `book_ibfk_1` FOREIGN KEY (`user_id`) REFERENCES `user` (`user_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;

-- ---------------- 初始账号（密码都是 123456） ----------------
-- admin：管理员，能看用户管理、能增删改图书
-- user1 / user2：普通用户，只能借书还书、看自己的借阅
INSERT INTO `user` (`user_id`, `user_name`, `phone_num`, `borrow_num`, `password`, `age`, `role`)
VALUES ('admin', '系统管理员', '13800000000', 0, '123456', 30, 'admin'),
       ('user1', '张三', '13900000001', 0, '123456', 20, 'user'),
       ('user2', '李四', '13900000002', 0, '123456', 21, 'user');

-- ---------------- 示例图书 ----------------
INSERT INTO `book` (`id`, `name`, `author`, `variety`, `borrowed`, `user_id`)
VALUES ('b001', '三体', '刘慈欣', '科幻', 0, NULL),
       ('b002', '活着', '余华', '小说', 0, NULL),
       ('b003', '深入理解Java虚拟机', '周志明', '计算机', 0, NULL),
       ('b004', 'MyBatis从入门到精通', '刘增辉', '计算机', 0, NULL),
       ('b005', '人类简史', '尤瓦尔·赫拉利', '历史', 0, NULL),
       ('b006', '算法导论', 'Thomas H. Cormen', '计算机', 0, NULL);
