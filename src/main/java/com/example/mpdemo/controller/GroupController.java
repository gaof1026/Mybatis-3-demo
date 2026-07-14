package com.example.mpdemo.controller;

import com.example.mpdemo.entity.Group;
import com.example.mpdemo.entity.User;
import com.example.mpdemo.service.GroupService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import java.util.*;
import java.util.stream.Stream;

@RestController
@RequestMapping("/api/groups")
public class GroupController {

    @Resource
    private GroupService groupService;

    /**
     * GET /api/groups/with-users
     * <p>
     * BUG 演示端点：
     * 1. 直接返回 List 不会报错 — List<Group> groups 正常映射
     * 2. 但如果展开 users 列表并转为具体类型就会炸
     */
    @GetMapping("/with-users")
    public Map<String, Object> withUsers() {
        // 这一行不会报错
        List<Group> groups = groupService.listAllWithUsers();

        Map<String, Object> result = new HashMap<>();
        result.put("total", groups.size());
        Optional<User> userOptional = Optional.of(groups)
                .map(Collection::stream)
                .flatMap(Stream::findFirst)
                .map(Group::getUsers)
                .map(Collection::stream)
                .flatMap(Stream::findFirst);

        try {
            // ★ BUG 触发器：尝试取出并转为 User
            User user = userOptional.orElse(new User());
            result.put("firstUser", user.getUserName());
            result.put("status", "OK");
        } catch (ClassCastException e) {
            result.put("status", "ERROR");
            result.put("error", "ClassCastException: UserError cannot be cast to User");
            result.put("reason", "XML collection ofType=UserError, but Group.users is List<User>");
        }
        return result;
    }

    /**
     * GET /api/groups/with-users-correct
     * <p>
     * 正确版本 — ofType=User，不会抛出 ClassCastException
     */
    @GetMapping("/with-users-correct")
    public Map<String, Object> withUsersCorrect() {
        List<Group> groups = groupService.listAllWithUsersCorrect();

        Map<String, Object> result = new HashMap<>();
        result.put("total", groups.size());
        Optional<User> userOptional = Optional.of(groups)
                .map(Collection::stream)
                .flatMap(Stream::findFirst)
                .map(Group::getUsers)
                .map(Collection::stream)
                .flatMap(Stream::findFirst);

        User user = userOptional.orElse(new User());
        result.put("firstUser", user.getUserName());
        result.put("status", "OK");
        return result;
    }
}
