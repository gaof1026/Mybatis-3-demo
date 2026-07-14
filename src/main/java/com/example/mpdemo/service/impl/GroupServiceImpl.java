package com.example.mpdemo.service.impl;

import com.example.mpdemo.entity.Group;
import com.example.mpdemo.mapper.GroupMapper;
import com.example.mpdemo.service.GroupService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.List;

@Service
public class GroupServiceImpl implements GroupService {

    @Resource
    private GroupMapper groupMapper;

    @Override
    public List<Group> listAllWithUsers() {
        // 这里的 groups 返回的每个 Group 里 users 字段实际是 List<UserError>
        // 但 List<Group> groups 这一行不会报错，因为泛型擦除
        return groupMapper.selectAllWithUsers();
    }

    @Override
    public List<Group> listAllWithUsersCorrect() {
        return groupMapper.selectAllWithUsersCorrect();
    }
}
