package com.qidianit.rag.auth.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.dto.DictItemRequest;
import com.qidianit.rag.auth.dto.DictTypeRequest;
import com.qidianit.rag.auth.entity.SysDictItem;
import com.qidianit.rag.auth.entity.SysDictType;
import com.qidianit.rag.auth.mapper.SysDictItemMapper;
import com.qidianit.rag.auth.mapper.SysDictTypeMapper;
import com.qidianit.rag.auth.service.DictService;
import com.qidianit.rag.auth.vo.DictItemVO;
import com.qidianit.rag.auth.vo.DictTypeVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 数据字典服务实现
 *
 * @author 戴着假发的程序员
 */
@Service
public class DictServiceImpl implements DictService {

    private static final Logger log = LoggerFactory.getLogger(DictServiceImpl.class);

    /**
     * 内置字典前缀
     *
     * <p>以 sys_ 开头的字典是随表结构一起发布的（性别、通用状态、公告类型……），
     * 代码或种子数据里直接按名字引用。允许删除它们，等于允许把系统的默认枚举删掉，
     * 之后所有引用它的页面都会拿到空下拉，而且报错信息极难定位。
     * 想让它不起作用，正确做法是"停用"，不是"删除"。
     */
    private static final String BUILTIN_PREFIX = "sys_";

    private final SysDictTypeMapper typeMapper;
    private final SysDictItemMapper itemMapper;

    public DictServiceImpl(SysDictTypeMapper typeMapper, SysDictItemMapper itemMapper) {
        this.typeMapper = typeMapper;
        this.itemMapper = itemMapper;
    }

    // ================================================================== 类型

    @Override
    public PageResult<DictTypeVO> pageTypes(long pageNum, long pageSize, String keyword) {
        String kw = StringUtils.hasText(keyword) ? keyword.trim() : null;
        Page<DictTypeVO> page = typeMapper.selectTypePage(new Page<>(pageNum, pageSize), kw);
        return new PageResult<>(page.getCurrent(), page.getSize(), page.getTotal(), page.getRecords());
    }

    @Override
    public DictTypeVO createType(DictTypeRequest req, Long opUserId) {
        String code = req.getDictType().trim();
        checkTypeCodeUnique(code, null);

        SysDictType type = new SysDictType();
        type.setDictName(req.getDictName().trim());
        type.setDictType(code);
        type.setStatus(req.getStatus() == null ? 0 : req.getStatus());
        type.setRemark(req.getRemark());
        type.setCreateBy(opUserId);
        typeMapper.insert(type);

        log.info("新增字典类型 id={} dictType={} op={}", type.getId(), code, opUserId);
        return toTypeVO(type, 0L);
    }

    @Override
    public DictTypeVO updateType(Long id, DictTypeRequest req, Long opUserId) {
        SysDictType type = requireType(id);

        // 编码创建后不可改：实现层面直接忽略请求值。
        // 前端置灰只是体验，后端忽略才是保证——绕过页面直接调接口同样改不了。
        //
        // 用 LambdaUpdateWrapper 而不是 updateById：备注是可空列，
        // updateById 默认跳过 null（NOT_NULL 策略），"清空备注"会保存失败且没有任何报错。
        int status = req.getStatus() == null ? type.getStatus() : req.getStatus();
        typeMapper.update(null, new LambdaUpdateWrapper<SysDictType>()
                .eq(SysDictType::getId, id)
                .set(SysDictType::getDictName, req.getDictName().trim())
                .set(SysDictType::getStatus, status)
                .set(SysDictType::getRemark, req.getRemark())
                .set(SysDictType::getUpdateBy, opUserId));

        log.info("修改字典类型 id={} dictType={} status={} op={}", id, type.getDictType(), status, opUserId);
        type.setDictName(req.getDictName().trim());
        type.setStatus(status);
        type.setRemark(req.getRemark());
        return toTypeVO(type, typeMapper.countItemsByType(type.getDictType()));
    }

    @Override
    public void deleteType(Long id) {
        SysDictType type = requireType(id);

        if (type.getDictType().startsWith(BUILTIN_PREFIX)) {
            throw new BizException(400, "内置字典「" + type.getDictName() + "」不允许删除，如需停用请修改状态");
        }

        long items = typeMapper.countItemsByType(type.getDictType());
        if (items > 0) {
            // 不做级联删除：删一个类型顺手带走 20 个字典项，操作者未必知道影响多大。
            // 让他先把项清空，是刻意的流程摩擦（和"有用户的角色不能删"是同一个思路）。
            throw new BizException(400, "该字典下还有 " + items + " 个字典项，请先删除字典项后再删除字典");
        }

        // 物理删除，不用 deleteById：uk_dict_type 唯一索引 + 逻辑删除 =
        // 编码被永久占用，删掉后无法重建同名编码（详见 Mapper javadoc）
        typeMapper.deletePhysically(id);
        log.info("删除字典类型 id={} dictType={}", id, type.getDictType());
    }

    // ================================================================ 字典项

    @Override
    public PageResult<DictItemVO> pageItems(long pageNum, long pageSize, String dictType, String keyword) {
        if (!StringUtils.hasText(dictType)) {
            throw new BizException(400, "请先选择左侧的字典类型");
        }
        String kw = StringUtils.hasText(keyword) ? keyword.trim() : null;
        Page<DictItemVO> page = itemMapper.selectItemPage(new Page<>(pageNum, pageSize), dictType, kw);
        return new PageResult<>(page.getCurrent(), page.getSize(), page.getTotal(), page.getRecords());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DictItemVO createItem(DictItemRequest req, Long opUserId) {
        String dictType = req.getDictType().trim();
        SysDictType type = requireTypeByCode(dictType);

        if (type.getStatus() != null && type.getStatus() == 1) {
            throw new BizException(400, "字典「" + type.getDictName() + "」已停用，不能新增字典项");
        }

        String value = req.getItemValue().trim();
        checkItemValueUnique(dictType, value, null);

        SysDictItem item = new SysDictItem();
        item.setDictType(dictType);
        item.setItemLabel(req.getItemLabel().trim());
        item.setItemValue(value);
        item.setTagType(req.getTagType());
        item.setSort(req.getSort() == null ? 0 : req.getSort());
        item.setIsDefault(req.getIsDefault() == null ? 0 : req.getIsDefault());
        item.setStatus(req.getStatus() == null ? 0 : req.getStatus());
        item.setRemark(req.getRemark());
        item.setCreateBy(opUserId);
        itemMapper.insert(item);

        if (item.getIsDefault() == 1) {
            clearOtherDefaults(dictType, item.getId());
        }

        log.info("新增字典项 id={} dictType={} value={} op={}", item.getId(), dictType, value, opUserId);
        return toItemVO(item);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DictItemVO updateItem(Long id, DictItemRequest req, Long opUserId) {
        SysDictItem item = requireItem(id);

        // 字典项不允许"搬家"：从 A 类型挪到 B 类型，等于悄悄改变了 A 的下拉数据。
        // 这里直接用库里的 dictType 覆盖请求值，让跨类型修改这条路彻底走不通。
        String dictType = item.getDictType();

        String value = req.getItemValue().trim();
        checkItemValueUnique(dictType, value, id);

        /*
         * 这里用 LambdaUpdateWrapper 而不是 updateById，原因是后者会跳过 null 字段。
         * tagType / remark 都是可空列，用户"清空备注"这种正常操作，
         * 用 updateById 会表现为"点了保存但没生效"——排查半天才发现是 ORM 的默认策略。
         */
        LambdaUpdateWrapper<SysDictItem> uw = new LambdaUpdateWrapper<SysDictItem>()
                .eq(SysDictItem::getId, id)
                .set(SysDictItem::getItemLabel, req.getItemLabel().trim())
                .set(SysDictItem::getItemValue, value)
                .set(SysDictItem::getTagType, req.getTagType())
                .set(SysDictItem::getSort, req.getSort() == null ? item.getSort() : req.getSort())
                .set(SysDictItem::getIsDefault, req.getIsDefault() == null ? item.getIsDefault() : req.getIsDefault())
                .set(SysDictItem::getStatus, req.getStatus() == null ? item.getStatus() : req.getStatus())
                .set(SysDictItem::getRemark, req.getRemark())
                .set(SysDictItem::getUpdateBy, opUserId);
        itemMapper.update(null, uw);

        if (req.getIsDefault() != null && req.getIsDefault() == 1) {
            clearOtherDefaults(dictType, id);
        }

        log.info("修改字典项 id={} dictType={} value={} op={}", id, dictType, value, opUserId);
        return toItemVO(itemMapper.selectById(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteItem(Long id) {
        SysDictItem item = requireItem(id);
        // 同样物理删除：uk_type_value 唯一索引会让"删掉的值"无法重建
        itemMapper.deletePhysically(id);
        log.info("删除字典项 id={} dictType={} value={}", id, item.getDictType(), item.getItemValue());
    }

    @Override
    public List<DictItemVO> listEnabledItems(String dictType) {
        if (!StringUtils.hasText(dictType)) {
            throw new BizException(400, "字典编码不能为空");
        }
        return itemMapper.selectEnabledItems(dictType.trim());
    }

    // ------------------------------------------------------------ 校验与组装

    private SysDictType requireType(Long id) {
        SysDictType type = typeMapper.selectById(id);
        if (type == null) {
            throw new BizException(404, "字典类型不存在或已被删除");
        }
        return type;
    }

    private SysDictType requireTypeByCode(String dictType) {
        SysDictType type = typeMapper.selectOne(new LambdaQueryWrapper<SysDictType>()
                .eq(SysDictType::getDictType, dictType));
        if (type == null) {
            throw new BizException(404, "字典类型 " + dictType + " 不存在");
        }
        return type;
    }

    private SysDictItem requireItem(Long id) {
        SysDictItem item = itemMapper.selectById(id);
        if (item == null) {
            throw new BizException(404, "字典项不存在或已被删除");
        }
        return item;
    }

    private void checkTypeCodeUnique(String dictType, Long excludeId) {
        Long count = typeMapper.selectCount(new LambdaQueryWrapper<SysDictType>()
                .eq(SysDictType::getDictType, dictType)
                .ne(excludeId != null, SysDictType::getId, excludeId));
        if (count != null && count > 0) {
            throw new BizException(400, "字典编码 " + dictType + " 已存在");
        }
    }

    private void checkItemValueUnique(String dictType, String itemValue, Long excludeId) {
        Long count = itemMapper.selectCount(new LambdaQueryWrapper<SysDictItem>()
                .eq(SysDictItem::getDictType, dictType)
                .eq(SysDictItem::getItemValue, itemValue)
                .ne(excludeId != null, SysDictItem::getId, excludeId));
        if (count != null && count > 0) {
            throw new BizException(400, "该字典下键值 " + itemValue + " 已存在");
        }
    }

    /**
     * 同一类型下只保留一个默认项
     *
     * <p>用一条 update 批量重置，别在循环里逐条改——那是 N 次往返，
     * 而且中间态可能被并发读到两个默认项。
     */
    private void clearOtherDefaults(String dictType, Long keepId) {
        itemMapper.update(null, new LambdaUpdateWrapper<SysDictItem>()
                .eq(SysDictItem::getDictType, dictType)
                .ne(SysDictItem::getId, keepId)
                .eq(SysDictItem::getIsDefault, 1)
                .set(SysDictItem::getIsDefault, 0));
    }

    private DictTypeVO toTypeVO(SysDictType t, Long itemCount) {
        DictTypeVO vo = new DictTypeVO();
        vo.setId(t.getId());
        vo.setDictName(t.getDictName());
        vo.setDictType(t.getDictType());
        vo.setStatus(t.getStatus());
        vo.setRemark(t.getRemark());
        vo.setItemCount(itemCount);
        vo.setCreateTime(t.getCreateTime());
        return vo;
    }

    private DictItemVO toItemVO(SysDictItem i) {
        DictItemVO vo = new DictItemVO();
        vo.setId(i.getId());
        vo.setDictType(i.getDictType());
        vo.setItemLabel(i.getItemLabel());
        vo.setItemValue(i.getItemValue());
        vo.setTagType(i.getTagType());
        vo.setSort(i.getSort());
        vo.setIsDefault(i.getIsDefault());
        vo.setStatus(i.getStatus());
        vo.setRemark(i.getRemark());
        vo.setCreateTime(i.getCreateTime());
        return vo;
    }
}
