package com.example.mapper;

import com.example.dto.UserProfileUpdateDTO;
import com.example.entity.User;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface UserMapper {

    void insert(User user);

    /**
     * 仅更新白名单资料字段（name/avatar/phone/email/sex/info/birth），
     * 绝不触碰 username/role/status/password/create_time
     */
    void updateProfile(UserProfileUpdateDTO dto);

    User selectByUsername(String username);

    void deleteById(Integer id);

    void updateById(User user);

    User selectById(Integer id);

    List<User> selectAll(User user);

    void updateStatus(@Param("id") Integer id, @Param("status") String status);

    @Update("update user set password = #{password}, token_version = token_version + 1 where id = #{id}")
    int updatePasswordAndIncrementTokenVersion(@Param("id") Integer id, @Param("password") String password);
}
