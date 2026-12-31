package com.example.mapper;

import com.example.dto.IdCountDTO;
import com.example.entity.Collect;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface CollectMapper {

    void insert(Collect collect);

    Collect selectUserCollect(Collect collect);

    void deleteById(Integer id);

    int selectByFidAndModule(@Param("fid") Integer fid, @Param("module") String module);

    /** P2-3：按多个 fid 批量统计收藏数（GROUP BY fid），返回 id=fid / cnt=数量 */
    List<IdCountDTO> countByFidsAndModule(@Param("fids") List<Integer> fids, @Param("module") String module);

    /** P2-3：某用户在一批目标中收藏过的 fid 集合 */
    List<Integer> selectFidsByUserAndModule(@Param("userId") Integer userId,
                                            @Param("module") String module,
                                            @Param("fids") List<Integer> fids);

    /** 删除某个业务对象下的全部收藏（级联清理） */
    void deleteByFidAndModule(@Param("fid") Integer fid, @Param("module") String module);

    /** 删除某用户的全部收藏 */
    void deleteByUserId(Integer userId);
}
