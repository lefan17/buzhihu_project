package com.example.mapper;

import com.example.dto.IdCountDTO;
import com.example.entity.Likes;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface LikesMapper {

    void insert(Likes likes);

    Likes selectUserLikes(Likes likes);

    void deleteById(Integer id);

    int selectByFidAndModule(@Param("fid") Integer fid, @Param("module") String module);

    /** P2-3：按多个 fid 批量统计点赞数（GROUP BY fid），返回 id=fid / cnt=数量 */
    List<IdCountDTO> countByFidsAndModule(@Param("fids") List<Integer> fids, @Param("module") String module);

    /** P2-3：某用户在一批目标中点赞过的 fid 集合 */
    List<Integer> selectFidsByUserAndModule(@Param("userId") Integer userId,
                                            @Param("module") String module,
                                            @Param("fids") List<Integer> fids);

    /** 删除某个业务对象下的全部点赞（级联清理） */
    void deleteByFidAndModule(@Param("fid") Integer fid, @Param("module") String module);

    /** 删除某用户的全部点赞 */
    void deleteByUserId(Integer userId);
}
