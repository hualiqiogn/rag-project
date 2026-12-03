package com.qidianit.rag.ingest.enums;

/**
 * 知识库成员角色（{@code kb_member.member_role}）
 *
 * <p>三级权限自上而下包含：owner 可管理（编辑/删除库、管理成员），editor 可写
 * （上传文档、触发索引），viewer 只读（查看文档与问答检索）。
 *
 * <p><b>owner 不通过本枚举对外授予</b>——owner 只在创建知识库时自动写入一条，
 * 成员管理接口拒绝 owner 角色，避免出现"两个 owner 互相移除"的死循环。
 * 码值与表列注释一致，<b>不要改字符串</b>：库里已有数据与前端展示全按它来。
 *
 * @author 戴着假发的程序员
 */
public enum KbMemberRoleEnum {

    /** 知识库创建者，自动写入，拥有全部管理权 */
    OWNER("owner", "创建者"),

    /** 可写成员：上传文档、触发索引、删除自己上传的文档 */
    EDITOR("editor", "可编辑"),

    /** 只读成员：查看文档列表与引用内容，可发起问答 */
    VIEWER("viewer", "只读");

    /** 存入 member_role 列的码值 */
    private final String code;

    /** 前端展示名 */
    private final String desc;

    KbMemberRoleEnum(String code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public String getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }

    /**
     * 按码值解析枚举
     *
     * @param code 存库的码值，如 owner
     * @return 对应枚举；未知码值返回 null，由调用方决定如何拒绝
     */
    public static KbMemberRoleEnum of(String code) {
        for (KbMemberRoleEnum role : values()) {
            if (role.code.equals(code)) {
                return role;
            }
        }
        return null;
    }
}
