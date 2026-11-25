package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 修改本人资料（前台「用户中心」用）
 *
 * <p>只能改这四个字段——<b>没有 status、没有 deptId、没有 roleIds、没有 userType</b>。
 * 用户自己能改的只有"我叫什么、怎么联系我"，
 * 决定"我能干什么"的字段一律留在管理端，这是权限设计的基本分界。
 *
 * @author 戴着假发的程序员
 */
@Data
public class ProfileRequest {

    @NotBlank(message = "昵称不能为空")
    @Size(max = 50, message = "昵称过长")
    private String nickname;

    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱过长")
    private String email;

    @Pattern(regexp = "^$|^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    private Integer gender;

    @Size(max = 255, message = "头像地址过长")
    private String avatar;
}
