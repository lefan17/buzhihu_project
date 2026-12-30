package com.example.mapper;

import com.example.entity.Report;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ReportMapper {

    void insert(Report report);

    List<Report> selectAll(Report report);

    Report selectById(Integer id);

    void updateById(Report report);

    /** 删除某个业务对象下的举报（级联清理） */
    int deleteByFidAndModule(@Param("module") String module, @Param("fid") Integer fid);

    /** 我的举报（仅本人可见） */
    List<Report> selectByUserId(Integer userId);

    /** 删除某用户提交的全部举报（删用户级联，避免孤儿） */
    int deleteByUserId(Integer userId);

    /** 同一用户对同一目标的待处理举报数（用于去重） */
    int countPendingByUserAndTarget(@Param("userId") Integer userId, @Param("module") String module, @Param("fid") Integer fid);
}
