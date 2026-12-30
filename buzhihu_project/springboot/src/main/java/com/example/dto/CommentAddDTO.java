package com.example.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public class CommentAddDTO {
    @NotBlank(message = "评论内容不能为空")
    @Size(max = 1000, message = "评论内容不能超过1000个字符")
    private String content;
    @NotNull(message = "评论对象不能为空")
    @Positive(message = "评论对象ID不合法")
    private Integer fid;
    @NotBlank(message = "评论模块不能为空")
    @Pattern(regexp = "博客|活动", message = "评论模块仅支持博客或活动")
    private String module;
    @Positive(message = "父评论ID不合法")
    private Integer pid;

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public Integer getFid() { return fid; }
    public void setFid(Integer fid) { this.fid = fid; }
    public String getModule() { return module; }
    public void setModule(String module) { this.module = module; }
    public Integer getPid() { return pid; }
    public void setPid(Integer pid) { this.pid = pid; }
}
