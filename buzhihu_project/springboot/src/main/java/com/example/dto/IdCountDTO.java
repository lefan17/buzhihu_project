package com.example.dto;

/**
 * 批量聚合统计结果：id 为分组键（fid/activity_id 等），cnt 为数量。
 * 用于 P2-3 的 GROUP BY 聚合查询，避免逐条 COUNT 造成 N+1。
 */
public class IdCountDTO {
    private Integer id;
    private Integer cnt;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public Integer getCnt() {
        return cnt;
    }

    public void setCnt(Integer cnt) {
        this.cnt = cnt;
    }
}
