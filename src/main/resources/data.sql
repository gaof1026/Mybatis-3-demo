-- ============================================================
-- H2 测试数据（Spring Boot 启动时自动执行）
-- ============================================================

INSERT INTO t_group (group_name, description) VALUES
('Developers', '开发团队'),
('QA Team', '测试团队');

INSERT INTO t_user (group_id, user_name, email, age) VALUES
(1, 'Alice', 'alice@example.com', 28),
(1, 'Bob', 'bob@example.com', 32),
(2, 'Charlie', 'charlie@example.com', 25);
