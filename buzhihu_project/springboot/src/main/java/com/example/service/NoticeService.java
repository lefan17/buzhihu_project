package com.example.service;

import com.example.utils.PageUtils;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import com.example.common.enums.ResultCodeEnum;
import com.example.entity.Account;
import com.example.entity.Notice;
import com.example.exception.CustomException;
import com.example.mapper.NoticeMapper;
import com.example.utils.TokenUtils;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import java.util.List;

/**
 * 公告信息表业务处理
 **/
@Service
public class NoticeService {

    @Resource
    private NoticeMapper noticeMapper;

    /**
     * 新增
     */
    public void add(Notice notice) {
        if (notice == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR);
        }
        notice.setTitle(validateText(notice.getTitle(), "公告标题"));
        notice.setContent(validateText(notice.getContent(), "公告内容"));
        notice.setTime(DateUtil.today());
        Account currentUser = TokenUtils.getCurrentUser();
        notice.setUser(currentUser.getUsername());
        noticeMapper.insert(notice);
    }

    /**
     * 删除
     */
    public void deleteById(Integer id) {
        noticeMapper.deleteById(id);
    }

    /**
     * 批量删除
     */
    public void deleteBatch(List<Integer> ids) {
        for (Integer id : ids) {
            noticeMapper.deleteById(id);
        }
    }

    /**
     * 修改
     * P2-5：校验目标公告存在（不存在返回 404），传入字段不得为空白，至少传 title/content 之一。
     */
    public void updateById(Notice notice) {
        if (notice == null || notice.getId() == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR);
        }
        Notice dbNotice = noticeMapper.selectById(notice.getId());
        if (dbNotice == null) {
            throw new CustomException(ResultCodeEnum.NOT_FOUND.code, "公告不存在");
        }
        if (notice.getTitle() == null && notice.getContent() == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "至少需要修改标题或内容");
        }
        if (notice.getTitle() != null) {
            notice.setTitle(validateText(notice.getTitle(), "公告标题"));
        }
        if (notice.getContent() != null) {
            notice.setContent(validateText(notice.getContent(), "公告内容"));
        }
        noticeMapper.updateById(notice);
    }

    private String validateText(String value, String label) {
        if (StrUtil.isBlank(value)) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, label + "不能为空");
        }
        return value.trim();
    }

    /**
     * 根据ID查询
     */
    public Notice selectById(Integer id) {
        return noticeMapper.selectById(id);
    }

    /**
     * 查询所有
     */
    public List<Notice> selectAll(Notice notice) {
        return noticeMapper.selectAll(notice);
    }

    /**
     * 分页查询
     */
    public PageInfo<Notice> selectPage(Notice notice, Integer pageNum, Integer pageSize) {
        PageUtils.startPage(pageNum, pageSize);
        List<Notice> list = noticeMapper.selectAll(notice);
        return PageInfo.of(list);
    }

}
