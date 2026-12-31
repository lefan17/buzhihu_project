package com.example.mapper;

import com.example.dto.IdCountDTO;
import com.example.entity.ActivitySign;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface ActivitySignMapper {

    @Insert("insert into activity_sign ( activity_id, user_id, time ) values ( #{activityId}, #{userId}, #{time})")
    void insert(ActivitySign activitySign);

    @Select("select * from activity_sign where activity_id = #{activityId} and user_id = #{userId}")
    ActivitySign selectByActivityIdAndUserId(@Param("activityId") Integer actId, @Param("userId") Integer userId);

    @Select("select count(*) from activity_sign where activity_id = #{activityId}")
    int countByActivityId(@Param("activityId") Integer activityId);

    /** P2-3：按多个 activity_id 批量统计报名数（GROUP BY activity_id），返回 id=activity_id / cnt=数量 */
    @Select("<script>select activity_id as id, count(*) as cnt from activity_sign where activity_id in " +
            "<foreach collection='activityIds' item='aid' open='(' separator=',' close=')'>#{aid}</foreach> " +
            "group by activity_id</script>")
    List<IdCountDTO> countByActivityIds(@Param("activityIds") List<Integer> activityIds);

    /** P2-3：某用户在一批活动中已报名的 activity_id 集合 */
    @Select("<script>select activity_id from activity_sign where user_id = #{userId} and activity_id in " +
            "<foreach collection='activityIds' item='aid' open='(' separator=',' close=')'>#{aid}</foreach></script>")
    List<Integer> selectActivityIdsByUser(@Param("userId") Integer userId,
                                          @Param("activityIds") List<Integer> activityIds);

    @Select("select activity_sign.*, activity.name as activityName, user.name as userName from activity_sign " +
            "left join activity on activity_sign.activity_id = activity.id " +
            "left join user on activity_sign.user_id = user.id " +
            "order by id desc")
    List<ActivitySign> selectAll(ActivitySign activitySign);

    @Select("select * from activity_sign where id = #{id}")
    ActivitySign selectById(@Param("id") Integer id);

    /** 查询某用户的全部报名记录（删用户前逐条回补名额） */
    @Select("select * from activity_sign where user_id = #{userId}")
    List<ActivitySign> selectByUserId(@Param("userId") Integer userId);

    /** 删除报名行，返回受影响行数（仅实际删除 1 行时才回补 sign_count） */
    @Delete("delete from activity_sign where id = #{id}")
    int deleteById(Integer id);

    /** 删除某用户的全部报名记录，返回受影响行数 */
    @Delete("delete from activity_sign where user_id = #{userId}")
    int deleteByUserId(@Param("userId") Integer userId);

    /** 删除某活动的全部报名记录，返回受影响行数 */
    @Delete("delete from activity_sign where activity_id = #{activityId}")
    int deleteByActivityId(@Param("activityId") Integer activityId);
}
