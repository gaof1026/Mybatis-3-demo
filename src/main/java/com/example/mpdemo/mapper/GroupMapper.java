package com.example.mpdemo.mapper;

import com.example.mpdemo.entity.Group;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface GroupMapper {

    /**
     * 联表查询所有 Group 及其关联的 User。
     * 结果映射见 GroupMapper.xml 中的 GroupWithUsersMap。
     */
    List<Group> selectAllWithUsers();
    List<Group> selectAllWithUsersCorrect();
}
