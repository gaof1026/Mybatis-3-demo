-- ============================================================
-- 数据库初始化脚本（H2 兼容版本）
-- 可在 H2 Web Console (http://localhost:9099/h2-console) 中手动执行
-- ============================================================

-- 组表
CREATE TABLE IF NOT EXISTS t_group (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    group_name  VARCHAR(100) NOT NULL,
    description VARCHAR(255)
);

-- 用户表
CREATE TABLE IF NOT EXISTS t_user (
    id        BIGINT AUTO_INCREMENT PRIMARY KEY,
    group_id  BIGINT       NOT NULL,
    user_name VARCHAR(100) NOT NULL,
    email     VARCHAR(100),
    age       INT
);

-- 测试数据
INSERT INTO t_group (group_name, description) VALUES
('Developers', '开发团队'),
('QA Team', '测试团队');

INSERT INTO t_user (group_id, user_name, email, age) VALUES
(1, 'Alice', 'alice@example.com', 28),
(1, 'Bob', 'bob@example.com', 32),
(2, 'Charlie', 'charlie@example.com', 25);
