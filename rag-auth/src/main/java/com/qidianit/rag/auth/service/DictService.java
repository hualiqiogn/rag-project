package com.qidianit.rag.auth.service;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.dto.DictItemRequest;
import com.qidianit.rag.auth.dto.DictTypeRequest;
import com.qidianit.rag.auth.vo.DictItemVO;
import com.qidianit.rag.auth.vo.DictTypeVO;

import java.util.List;

/**
 * 数据字典服务
 *
 * <p>字典是"两级结构"：类型（sys_dict_type）管"有哪些枚举"，
 * 字典项（sys_dict_item）管"这个枚举有哪些取值"。
 * 所以接口也分成两组，只有"取下拉数据源"是跨两级的。
 *
 * <p>四条业务红线：
 * <ol>
 *   <li>dictType 编码全局唯一，且创建后不可修改；</li>
 *   <li>类型下还有字典项时，不允许删除；</li>
 *   <li>内置类型（sys_ 开头，被代码/种子数据引用）只能停用，不能删除；</li>
 *   <li>同一个类型下 itemValue 唯一；设为默认项时自动取消其它项的默认。</li>
 * </ol>
 *
 * @author 戴着假发的程序员
 */
public interface DictService {

    // ------------------------------------------------------------------ 类型

    PageResult<DictTypeVO> pageTypes(long pageNum, long pageSize, String keyword);

    DictTypeVO createType(DictTypeRequest req, Long opUserId);

    DictTypeVO updateType(Long id, DictTypeRequest req, Long opUserId);

    void deleteType(Long id);

    // ------------------------------------------------------------------ 字典项

    PageResult<DictItemVO> pageItems(long pageNum, long pageSize, String dictType, String keyword);

    DictItemVO createItem(DictItemRequest req, Long opUserId);

    DictItemVO updateItem(Long id, DictItemRequest req, Long opUserId);

    void deleteItem(Long id);

    /**
     * 取某字典的可用字典项（前端下拉数据源）
     *
     * <p>三个过滤在 SQL 里一次做完：项正常、类型正常、未删除。
     * 业务代码不需要再判断 status——<b>能在 SQL 里过滤的，不要留到 Java 里过滤</b>。
     */
    List<DictItemVO> listEnabledItems(String dictType);
}
