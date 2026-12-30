package com.example.dto;

import jakarta.validation.constraints.NotNull;

public class BlogUpdateDTO extends BlogAddDTO {
    @NotNull(message = "博客ID不能为空")
    private Integer id;

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
}
