package com.qidianit.rag.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.ai.entity.AiModel;
import com.qidianit.rag.ai.vo.ModelOptionVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 大模型配置 Mapper
 *
 * <p>单条写入沿用 {@link BaseMapper}；查询全部写在 {@code AiModelMapper.xml}，
 * 因为要显式带 {@code deleted = 0}、要按类型过滤、要联表统计——
 * 这些语义在注解里写会很快失控。
 *
 * <p>方法命名按阿里手册：单个对象 {@code get}，多个对象 {@code list}，
 * 分页 {@code selectPage} 这一条保留旧前缀（与项目里既有的分页方法一致）。
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface AiModelMapper extends BaseMapper<AiModel> {

    /**
     * 分页查询未删除的模型（返回实体，脱敏在 Service 里做）
     *
     * <p>为什么不在 SQL 里直接脱敏：明文 Key 是加密存的，密文每次都不一样，
     * 只有解密后才能拿到"前 3 位 + 后 4 位"。脱敏放在 Java 里是必然选择。
     *
     * @param page      分页参数
     * @param modelType 类型筛选，可空
     * @param keyword   名称 / 编码模糊匹配，可空
     * @return 分页结果
     */
    Page<AiModel> selectEntityPage(Page<AiModel> page,
                                   @Param("modelType") Integer modelType,
                                   @Param("keyword") String keyword);

    /**
     * 按主键查未删除的模型（含密文 Key，供模型工厂解密使用）
     *
     * @param id 主键
     * @return 模型；不存在或已删除时返回 null
     */
    AiModel getById(@Param("id") Long id);

    /**
     * 按 (厂商, 编码, 类型) 查重
     *
     * <p>表上有 {@code uk_model} 唯一索引兜底，这里查一次只是为了把
     * "Duplicate entry" 翻译成人话提示。
     *
     * @param provider  厂商
     * @param modelCode 模型编码
     * @param modelType 类型
     * @param excludeId 要排除的主键（编辑时排除自己），可空
     * @return 命中的记录；没有时返回 null
     */
    AiModel getByCode(@Param("provider") String provider,
                      @Param("modelCode") String modelCode,
                      @Param("modelType") Integer modelType,
                      @Param("excludeId") Long excludeId);

    /**
     * 启用中的模型下拉
     *
     * @param modelType 类型筛选，可空表示全部
     * @return 下拉项，按类型、sort、id 排序
     */
    List<ModelOptionVO> listOptions(@Param("modelType") Integer modelType);

    /**
     * 把某类型下所有模型的"默认"标记清掉
     *
     * <p>is_default 是"同类型内唯一"，数据库唯一索引约束不了（对话和向量
     * 各要有一个默认），只能靠"先清后置"这一对操作保证。两步必须在同一事务里。
     *
     * @param modelType 类型
     * @return 影响行数
     */
    int clearDefault(@Param("modelType") Integer modelType);

    /**
     * 把指定模型置为默认
     *
     * @param id 主键
     * @return 影响行数
     */
    int markDefault(@Param("id") Long id);

    /**
     * 逻辑删除
     *
     * @param id       主键
     * @param updateBy 操作人
     * @return 影响行数；0 表示记录不存在或已删除
     */
    int removeById(@Param("id") Long id, @Param("updateBy") Long updateBy);
}
