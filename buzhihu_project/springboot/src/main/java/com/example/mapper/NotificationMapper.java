package com.example.mapper;

import com.example.entity.Notification;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface NotificationMapper {

    @Insert("insert into notification (user_id, actor_id, type, module, fid, content, is_read, time) " +
            "values (#{userId}, #{actorId}, #{type}, #{module}, #{fid}, #{content}, #{isRead}, #{time})")
    void insert(Notification notification);

    @Select("select n.*, u.name as actorName, u.avatar as actorAvatar " +
            "from notification n " +
            "left join user u on n.actor_id = u.id " +
            "where n.user_id = #{userId} " +
            "order by n.id desc")
    List<Notification> selectAll(@Param("userId") Integer userId);

    @Select("select count(*) from notification where user_id = #{userId} and is_read = 0")
    int unreadCount(@Param("userId") Integer userId);

    @Update("update notification set is_read = 1 where user_id = #{userId}")
    void readAll(@Param("userId") Integer userId);

    @Update("update notification set is_read = 1 where id = #{id} and user_id = #{userId}")
    void read(@Param("id") Integer id, @Param("userId") Integer userId);

    /** 删除某个业务对象下的通知（级联清理） */
    @Delete("delete from notification where module = #{module} and fid = #{fid}")
    void deleteByFidAndModule(@Param("module") String module, @Param("fid") Integer fid);

    /** 删除某用户的通知（作为接收人） */
    @Delete("delete from notification where user_id = #{userId}")
    void deleteByUserId(@Param("userId") Integer userId);

    /** 删除某 USER 作为触发人(actor)产生的通知，避免删用户后 actor_id 悬挂。
     *  排除 SYSTEM 通知（其 actor_id 恒为 null，此处再显式过滤 type，属防御式约束），
     *  确保删 USER 不会误删 ADMIN/系统发给其他用户的通知。 */
    @Delete("delete from notification where actor_id = #{userId} and (type is null or type <> 'SYSTEM')")
    void deleteByActorId(@Param("userId") Integer userId);
}
