package com.example.mapper;

import com.example.entity.Blog;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 操作blog相关数据接口
 */
public interface BlogMapper {

    /**
     * 新增
     */
    int insert(Blog blog);

    /**
     * 删除
     */
    int deleteById(Integer id);

    /**
     * 修改
     */
    int updateById(Blog blog);

    /**
     * 根据ID查询
     */
    Blog selectById(Integer id);

    /**
     * 查询所有
     */
    List<Blog> selectAll(Blog blog);

    /** P2-2：按标签候选从数据库取推荐候选（SQL 排序 + LIMIT，Java 再做精确标签匹配） */
    List<Blog> selectRecommend(@Param("blogId") Integer blogId, @Param("tags") List<String> tags);

    /** P2-3：按浏览量取热门博客（SQL 排序 + LIMIT，避免全量加载后在 Java 排序） */
    List<Blog> selectTop(@Param("limit") int limit);

    @Select("select * from blog where user_id = #{userId}")
    List<Blog> selectUserBlog(Integer userId);

    @Update("update blog set read_count = read_count + 1 where id = #{blogId}")
    void updateReadCount(Integer blogId);

    List<Blog> selectLike(Blog blog);

    List<Blog> selectComment(Blog blog);

    List<Blog> selectCollect(Blog blog);

    List<Blog> selectFollow(Blog blog);

    /** 删除某用户的全部博客 */
    int deleteByUserId(Integer userId);

    /** 分类被删除时把引用该分类的博客置空，避免悬挂 */
    int clearCategory(Integer categoryId);
}
























