package com.example.mpdemo.entity;

import lombok.Data;

import java.util.List;

@Data
public class Group {
    private Long id;
    private String groupName;
    private String description;

    /**
     * 关键字段: List<User> users
     * 如果 Mapper XML 中 collection ofType 写成 UserError，
     * MyBatis 不会在映射时校验，反射 setUsers(raw List) 可以塞入 UserError 对象。
     * 只有在 .getUsers().get(0) 并赋值给 User 时才会抛出 ClassCastException。
     */
    private List<User> users;
}
