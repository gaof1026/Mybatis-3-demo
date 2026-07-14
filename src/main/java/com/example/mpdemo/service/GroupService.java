package com.example.mpdemo.service;

import com.example.mpdemo.entity.Group;

import java.util.List;

public interface GroupService {

    List<Group> listAllWithUsers();

    List<Group> listAllWithUsersCorrect();
}
