package com.example.dto;

import jakarta.validation.constraints.NotNull;

public class ActivityUpdateDTO extends ActivityAddDTO {
    @NotNull(message = "活动ID不能为空")
    private Integer id;

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
}
