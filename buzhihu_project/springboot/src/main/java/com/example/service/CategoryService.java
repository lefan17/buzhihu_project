package com.example.service;

import com.example.utils.PageUtils;

import cn.hutool.core.util.StrUtil;
import com.example.common.enums.ResultCodeEnum;
import com.example.entity.Category;
import com.example.exception.CustomException;
import com.example.mapper.BlogMapper;
import com.example.mapper.CategoryMapper;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

/**
 * 博客分类业务处理
 **/
@Service
public class CategoryService {

    @Resource
    private CategoryMapper categoryMapper;

    @Resource
    private BlogMapper blogMapper;

    /**
     * 新增
     */
    public void add(Category category) {
        categoryMapper.insert(category);
    }

    /**
     * 删除（分类被引用时先置空 blog.category_id，避免悬挂）
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(Integer id) {
        blogMapper.clearCategory(id);
        categoryMapper.deleteById(id);
    }

    /**
     * 批量删除
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteBatch(List<Integer> ids) {
        for (Integer id : ids) {
            this.deleteById(id);
        }
    }

    /**
     * 修改
     * P2-5：校验目标分类存在（不存在返回 404），名称传入时不得为空白。
     */
    public void updateById(Category category) {
        if (category == null || category.getId() == null) {
            throw new CustomException(ResultCodeEnum.PARAM_ERROR);
        }
        Category dbCategory = categoryMapper.selectById(category.getId());
        if (dbCategory == null) {
            throw new CustomException(ResultCodeEnum.NOT_FOUND.code, "分类不存在");
        }
        if (category.getName() != null) {
            if (StrUtil.isBlank(category.getName())) {
                throw new CustomException(ResultCodeEnum.PARAM_ERROR.code, "分类名称不能为空");
            }
            category.setName(category.getName().trim());
        }
        categoryMapper.updateById(category);
    }

    /**
     * 根据ID查询
     */
    public Category selectById(Integer id) {
        return categoryMapper.selectById(id);
    }

    /**
     * 查询所有
     */
    public List<Category> selectAll(Category category) {
        return categoryMapper.selectAll(category);
    }

    /**
     * 分页查询
     */
    public PageInfo<Category> selectPage(Category category, Integer pageNum, Integer pageSize) {
        PageUtils.startPage(pageNum, pageSize);
        List<Category> list = categoryMapper.selectAll(category);
        return PageInfo.of(list);
    }

}
