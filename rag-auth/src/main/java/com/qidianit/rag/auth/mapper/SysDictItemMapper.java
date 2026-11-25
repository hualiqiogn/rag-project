package com.qidianit.rag.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.auth.entity.SysDictItem;
import com.qidianit.rag.auth.vo.DictItemVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 字典项 Mapper
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface SysDictItemMapper extends BaseMapper<SysDictItem> {

    /**
     * 分页查某字典下的字典项
     *
     * @param page     MP 分页对象
     * @param dictType 字典编码（必填，不允许跨类型混合展示）
     * @param keyword  模糊匹配标签或键值
     */
    Page<DictItemVO> selectItemPage(Page<DictItemVO> page,
                                    @Param("dictType") String dictType,
                                    @Param("keyword") String keyword);

    /**
     * 取某字典下"可用"的字典项（下拉数据源）
     *
     * <p>三个过滤条件缺一不可：项本身正常、所属类型也正常、未逻辑删除。
     * 只看项不看类型的话，运营把整个字典停用后，各业务页面的下拉还在正常返回——
     * 这种"停用不生效"的 bug 排查起来非常费劲。
     */
    List<DictItemVO> selectEnabledItems(@Param("dictType") String dictType);

    /**
     * 物理删除字典项
     *
     * <p>原因同 {@code SysDictTypeMapper#deletePhysically}：表上有
     * {@code uk_type_value(dict_type, item_value)} 唯一索引，
     * 逻辑删除会让"删掉的字典值"永久占用键值，无法重建。
     */
    int deletePhysically(@Param("id") Long id);
}
