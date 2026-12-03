package com.qidianit.rag.ingest.mapper;

import com.qidianit.rag.ingest.entity.KbMember;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 知识库成员 Mapper（kb_member，PG 库）
 *
 * <p>SQL 全部在 {@code mapper/KbMemberMapper.xml}：这里只声明方法与参数。
 * 唯一约束 {@code uk_kb_member(kb_id, user_id)} 是重复授权的最后防线，
 * 应用层先查一遍只是为了把数据库异常翻译成 409 人话。
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface KbMemberMapper {

    /**
     * 查某知识库的全部成员
     *
     * @param kbId 知识库主键
     * @return 成员列表，owner 排最前
     */
    List<KbMember> listByKbId(@Param("kbId") Long kbId);

    /**
     * 查某人在某库的授权记录
     *
     * @param kbId   知识库主键
     * @param userId 用户主键
     * @return 授权记录；未授权返回 null
     */
    KbMember getByKbIdAndUserId(@Param("kbId") Long kbId, @Param("userId") Long userId);

    /**
     * 新增授权
     *
     * @param member 成员记录（id 由序列生成）
     * @return 影响行数
     */
    int insertMember(KbMember member);

    /**
     * 移除某人某库的授权
     *
     * @param kbId   知识库主键
     * @param userId 用户主键
     * @return 影响行数；0 表示本来就没有这条授权
     */
    int deleteByKbIdAndUserId(@Param("kbId") Long kbId, @Param("userId") Long userId);

    /**
     * 清空某知识库的全部成员（删除知识库时随库清理）
     *
     * @param kbId 知识库主键
     * @return 影响行数
     */
    int deleteByKbId(@Param("kbId") Long kbId);
}
