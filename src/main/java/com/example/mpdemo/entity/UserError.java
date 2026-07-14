package com.example.mpdemo.entity;

import lombok.Data;

/**
 * 故意创建的"错误"实体类，用于演示 MyBatis 类型安全缺口。
 *
 * 当 Mapper XML 的 collection ofType="com.example.mpdemo.entity.UserError" 时，
 * MyBatis 会创建 UserError 对象而不是 User 对象，
 * 但由于 Java 泛型擦除，List<User> users 字段的 setter 在运行时接收的是 raw List，
 * 所以 List<UserError> 被塞进去不会报错。
 *
 * 只有当代码中显式将元素转型为 User 时才会炸 ClassCastException。
 */
@Data
public class UserError {
    private Long id;
    private Long groupId;
    private String userName;
}
