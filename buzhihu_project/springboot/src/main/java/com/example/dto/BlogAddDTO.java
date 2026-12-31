package com.example.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class BlogAddDTO {
    @NotBlank(message = "标题不能为空")
    @Size(max = 255, message = "标题不能超过255个字符")
    private String title;
    @NotBlank(message = "内容不能为空")
    private String content;
    @Size(max = 500, message = "简介不能超过500个字符")
    private String descr;
    @Size(max = 500, message = "封面地址不能超过500个字符")
    private String cover;
    @Size(max = 255, message = "标签不能超过255个字符")
    private String tags;
    @NotNull(message = "分类不能为空")
    private Integer categoryId;
    /**
     * 作者用户ID：仅管理员新建/管理端改归属时生效，普通用户提交会被服务端强制覆盖为本人ID。
     */
    private Integer userId;

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getDescr() { return descr; }
    public void setDescr(String descr) { this.descr = descr; }
    public String getCover() { return cover; }
    public void setCover(String cover) { this.cover = cover; }
    public String getTags() { return tags; }
    public void setTags(String tags) { this.tags = tags; }
    public Integer getCategoryId() { return categoryId; }
    public void setCategoryId(Integer categoryId) { this.categoryId = categoryId; }
    public Integer getUserId() { return userId; }
    public void setUserId(Integer userId) { this.userId = userId; }
}
