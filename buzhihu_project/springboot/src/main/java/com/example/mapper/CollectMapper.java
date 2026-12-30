package com.example.mapper;

import com.example.entity.Collect;
import org.apache.ibatis.annotations.Param;

public interface CollectMapper {

    void insert(Collect collect);

    Collect selectUserCollect(Collect collect);

    void deleteById(Integer id);

    int selectByFidAndModule(@Param("fid") Integer fid, @Param("module") String module);

    /** 删除某个业务对象下的全部收藏（级联清理） */
    void deleteByFidAndModule(@Param("fid") Integer fid, @Param("module") String module);

    /** 删除某用户的全部收藏 */
    void deleteByUserId(Integer userId);
}