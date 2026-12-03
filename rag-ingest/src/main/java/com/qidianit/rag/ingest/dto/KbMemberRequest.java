package com.qidianit.rag.ingest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 知识库成员授权请求
 *
 * <p>{@code memberName} 由前端从用户列表接口一并带入后冗余存储：
 * ingest 连 PG 库查不到 auth 库的 sys_user，与其引入跨服务查询，
 * 不如授权时把昵称快照下来——用户改昵称后成员列表显示旧值，是可接受的取舍。
 *
 * @author 戴着假发的程序员
 */
@Data
public class KbMemberRequest {

    /**
     * 被授权用户的主键
     *
     * <p>不是登录名：主键稳定不重名，auth 侧用户列表接口返回的就是它。
     */
    @NotNull(message = "用户不能为空")
    private Long userId;

    /** 被授权用户的昵称（冗余快照，可空） */
    @Size(max = 64, message = "昵称长度不能超过 64")
    private String memberName;

    /**
     * 授权角色：editor / viewer
     *
     * <p>owner 不在可传范围内——owner 只在创建知识库时自动写入，
     * 传 owner 会被 Service 拒绝，避免出现第二个创建者。
     */
    @NotBlank(message = "角色不能为空")
    private String memberRole;
}
