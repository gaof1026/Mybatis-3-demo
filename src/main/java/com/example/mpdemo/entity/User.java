package com.example.mpdemo.entity;

import lombok.Data;

@Data
public class User {
    private Long id;
    private Long groupId;
    private String userName;
    private String email;
    private Integer age;
}
