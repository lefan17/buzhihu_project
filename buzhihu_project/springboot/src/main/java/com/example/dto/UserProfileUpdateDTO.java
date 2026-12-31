package com.example.dto;

/**
 * 用户资料更新传输对象（白名单字段）。
 * 仅允许修改展示类字段：姓名 / 头像 / 电话 / 邮箱 / 性别 / 简介 / 生日。
 * 不含 username / role / status / password / createTime，从传输层彻底阻断批量赋值提权。
 */
public class UserProfileUpdateDTO {

    private Integer id;
    private String name;
    private String avatar;
    private String phone;
    private String email;
    private String sex;
    private String info;
    private String birth;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getAvatar() {
        return avatar;
    }

    public void setAvatar(String avatar) {
        this.avatar = avatar;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getSex() {
        return sex;
    }

    public void setSex(String sex) {
        this.sex = sex;
    }

    public String getInfo() {
        return info;
    }

    public void setInfo(String info) {
        this.info = info;
    }

    public String getBirth() {
        return birth;
    }

    public void setBirth(String birth) {
        this.birth = birth;
    }
}
