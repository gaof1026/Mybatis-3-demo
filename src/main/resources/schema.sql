-- ============================================================
-- H2 内存数据库 DDL（Spring Boot 启动时自动执行）
-- ============================================================

CREATE TABLE IF NOT EXISTS t_group (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    group_name  VARCHAR(100) NOT NULL,
    description VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS t_user (
    id        BIGINT AUTO_INCREMENT PRIMARY KEY,
    group_id  BIGINT       NOT NULL,
    user_name VARCHAR(100) NOT NULL,
    email     VARCHAR(100),
    age       INT
);
