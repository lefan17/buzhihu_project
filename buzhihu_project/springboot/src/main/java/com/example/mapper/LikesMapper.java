package com.example.mapper;

import com.example.entity.Likes;
import org.apache.ibatis.annotations.Param;

public interface LikesMapper {

    void insert(Likes likes);

    Likes selectUserLikes(Likes likes);

    void deleteById(Integer id);

    int selectByFidAndModule(@Param("fid") Integer fid, @Param("module") String module);

    /** 删除某个业务对象下的全部点赞（级联清理） */
    void deleteByFidAndModule(@Param("fid") Integer fid, @Param("module") String module);

    /** 删除某用户的全部点赞 */
    void deleteByUserId(Integer userId);
}