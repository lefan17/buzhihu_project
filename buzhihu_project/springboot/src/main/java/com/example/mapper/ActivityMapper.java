package com.example.mapper;

import com.example.entity.Activity;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 操作activity相关数据接口
 */
public interface ActivityMapper {

    /**
     * 新增
     */
    int insert(Activity activity);

    /**
     * 删除
     */
    int deleteById(Integer id);

    /**
     * 修改
     */
    int updateById(Activity activity);

    /**
     * 根据ID查询
     */
    Activity selectById(Integer id);

    /**
     * 查询所有
     */
    List<Activity> selectAll(Activity activity);

    /** P2-3：按浏览量取热门活动（SQL 排序 + LIMIT，避免全量加载后在 Java 排序） */
    List<Activity> selectTop(@Param("limit") int limit);

    @Update("update activity set read_count = read_count + 1 where id = #{activityId}")
    void updateReadCount(Integer activityId);

    List<Activity> selectUser(Activity activity);

    List<Activity> selectLike(Activity activity);

    List<Activity> selectCollect(Activity activity);

    List<Activity> selectComment(Activity activity);

    /** 查询某创建人的活动 */
    List<Activity> selectByUserId(Integer userId);

    /** 删除某创建人的全部活动 */
    int deleteByUserId(Integer userId);

    /**
     * 原子占用一个报名名额：仅当未满员（max_count=0 表示不限）时 sign_count+1。
     * 返回受影响行数：0 表示已满员或活动不存在。
     */
    @Update("update activity set sign_count = sign_count + 1 where id = #{activityId} and (max_count is null or max_count = 0 or sign_count < max_count)")
    int incrementSignCount(Integer activityId);

    /** 取消报名回补名额（不小于 0） */
    @Update("update activity set sign_count = greatest(sign_count - 1, 0) where id = #{activityId}")
    int decrementSignCount(Integer activityId);
}
