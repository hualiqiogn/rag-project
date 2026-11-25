package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 后台编辑用户的请求
 *
 * <p>与 {@link UserCreateRequest} 的差别只有两条，但这两条都很关键：
 * <ul>
 *   <li><b>没有 username</b>：账号名一旦创建就不该改。JWT 里冻结着 username，
 *       改了之后旧 Token 里还是老名字，日志和审计会前后对不上；</li>
 *   <li><b>没有 password</b>：改密码走独立的 {@code PUT /auth/users/{id}/password}，
 *       因为改密码要同时更新 {@code pwd_update_time}，还要（可选地）踢掉旧会话，
 *       不是一个"顺手带上"的字段。</li>
 * </ul>
 *
 * @author 戴着假发的程序员
 */
@Data
public class UserUpdateRequest {

    @NotBlank(message = "昵称不能为空")
    @Size(max = 50, message = "昵称过长")
    private String nickname;

    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱过长")
    private String email;

    @Pattern(regexp = "^$|^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    private Integer gender;

    private Long deptId;

    private Integer status;

    @Size(max = 500, message = "备注过长")
    private String remark;

    /** 角色 ID 列表；传 null 表示不改角色（前台用户没有角色可改，走这里会被忽略） */
    private List<Long> roleIds;
}
