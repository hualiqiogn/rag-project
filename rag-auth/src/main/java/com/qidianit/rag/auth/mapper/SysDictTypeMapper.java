package com.qidianit.rag.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.auth.entity.SysDictType;
import com.qidianit.rag.auth.vo.DictTypeVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 字典类型 Mapper
 *
 * <p>接口只有方法签名，SQL 全在 {@code resources/mapper/SysDictTypeMapper.xml}。
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface SysDictTypeMapper extends BaseMapper<SysDictType> {

    /**
     * 分页查字典类型，带"该类型下字典项数量"
     *
     * @param page    MP 分页对象（插件自动拼 limit / count）
     * @param keyword 模糊匹配字典名称或编码
     */
    Page<DictTypeVO> selectTypePage(Page<DictTypeVO> page, @Param("keyword") String keyword);

    /**
     * 数某类型下的字典项数量（删除类型前的校验用）
     */
    long countItemsByType(@Param("dictType") String dictType);

    /**
     * 物理删除字典类型
     *
     * <p><b>为什么这里绕过 MyBatis-Plus 的 {@code deleteById}（逻辑删除）</b>：
     * 表上有 {@code uk_dict_type} 唯一索引，逻辑删除只是把 {@code deleted} 置 1，
     * 行还在索引里占着位置。结果就是——删掉 {@code test_color} 之后，
     * 再想新建同名编码会撞 <code>Duplicate entry</code>，而前台又"看不到"这条记录，
     * 现象是「编码明明没人用，却提示已存在」，极难排查。
     *
     * <p>唯一索引与逻辑删除天然互斥，两种解法：
     * <ol>
     *   <li>唯一索引带上 {@code deleted}（{@code uk(dict_type, deleted)}）——
     *       只允许"删一次"，删两次又冲突，属于打补丁；</li>
     *   <li><b>配置类数据直接物理删除</b>——本项目选这个。</li>
     * </ol>
     * 判断标准是「这条数据需不需要留痕」：字典是配置，删了就删了；
     * 用户、角色、菜单有审计与追溯需求，继续用逻辑删除。别一刀切。
     */
    int deletePhysically(@Param("id") Long id);
}
