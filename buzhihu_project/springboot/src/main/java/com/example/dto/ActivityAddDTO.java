package com.example.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class ActivityAddDTO {
    @NotBlank(message = "活动名称不能为空")
    @Size(max = 255, message = "活动名称不能超过255个字符")
    private String name;
    @Size(max = 500, message = "活动简介不能超过500个字符")
    private String descr;
    @NotBlank(message = "开始日期不能为空")
    @Pattern(regexp = "^\\d{4}-\\d{2}-\\d{2}$", message = "开始日期格式须为yyyy-MM-dd")
    private String start;
    @NotBlank(message = "结束日期不能为空")
    @Pattern(regexp = "^\\d{4}-\\d{2}-\\d{2}$", message = "结束日期格式须为yyyy-MM-dd")
    private String end;
    @Size(max = 255, message = "活动形式不能超过255个字符")
    private String form;
    @Size(max = 500, message = "活动地址不能超过500个字符")
    private String address;
    @Size(max = 255, message = "主办方不能超过255个字符")
    private String host;
    private String content;
    @Size(max = 500, message = "封面地址不能超过500个字符")
    private String cover;
    @NotNull(message = "报名人数上限不能为空")
    @Min(value = 0, message = "报名人数上限不能小于0")
    @Max(value = 100000, message = "报名人数上限不能超过100000")
    private Integer maxCount;
    /**
     * 作者用户ID：仅管理员新建/管理端改归属时使用，须为存在、未被封禁的 USER；普通用户提交活动会被服务端拒绝（403），不会覆盖为本人。
     */
    private Integer userId;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescr() { return descr; }
    public void setDescr(String descr) { this.descr = descr; }
    public String getStart() { return start; }
    public void setStart(String start) { this.start = start; }
    public String getEnd() { return end; }
    public void setEnd(String end) { this.end = end; }
    public String getForm() { return form; }
    public void setForm(String form) { this.form = form; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getCover() { return cover; }
    public void setCover(String cover) { this.cover = cover; }
    public Integer getMaxCount() { return maxCount; }
    public void setMaxCount(Integer maxCount) { this.maxCount = maxCount; }
    public Integer getUserId() { return userId; }
    public void setUserId(Integer userId) { this.userId = userId; }
}
