package com.qidianit.rag.auth.service.impl;

import com.qidianit.rag.auth.dto.DeptRequest;
import com.qidianit.rag.auth.entity.SysDept;
import com.qidianit.rag.auth.mapper.SysDeptMapper;
import com.qidianit.rag.auth.service.DeptService;
import com.qidianit.rag.auth.vo.DeptNodeVO;
import com.qidianit.rag.auth.vo.DeptVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 部门服务实现：树查询 + 增删改 + ancestors 维护
 *
 * <p><b>ancestors（祖级路径）是这张表的灵魂</b>：查"某部门的所有子孙"
 * 不用递归，一条 like 前缀匹配搞定——代价是每次增改都要维护它。
 * 写入逻辑收敛在本类，别的调用方永远不碰 ancestors 字段。
 *
 * @author 戴着假发的程序员
 */
@Service
public class DeptServiceImpl implements DeptService {

    private static final Logger log = LoggerFactory.getLogger(DeptServiceImpl.class);

    /** 根部门的 parentId 约定值 */
    private static final long ROOT_PARENT_ID = 0L;

    /** 状态：正常 */
    private static final int STATUS_ENABLED = 0;

    private final SysDeptMapper deptMapper;

    public DeptServiceImpl(SysDeptMapper deptMapper) {
        this.deptMapper = deptMapper;
    }

    @Override
    public List<DeptVO> listEnabled() {
        return deptMapper.selectEnabled();
    }

    /**
     * 部门树：平铺查全量，内存组装（LinkedHashMap 保排序）
     *
     * @return 树形结构
     */
    @Override
    public List<DeptNodeVO> tree() {
        Map<Long, DeptNodeVO> nodeMap = new LinkedHashMap<>();
        for (SysDept dept : deptMapper.selectAllDepts()) {
            nodeMap.put(dept.getId(), toNode(dept));
        }
        List<DeptNodeVO> roots = new java.util.ArrayList<>();
        for (DeptNodeVO node : nodeMap.values()) {
            DeptNodeVO parent = nodeMap.get(node.getParentId());
            if (node.getParentId() == null || node.getParentId() == ROOT_PARENT_ID || parent == null) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }
        return roots;
    }

    /**
     * 新增部门
     *
     * @param req        部门信息
     * @param operatorId 操作人
     * @return 新部门 ID
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(DeptRequest req, Long operatorId) {
        SysDept parent = requireParent(req.getParentId());

        SysDept dept = new SysDept();
        applyRequest(dept, req);
        // 祖级路径 = 父的路径 + 父 ID；父是根（0）时路径就是 "0"
        String parentAncestors = parent == null ? "" : parent.getAncestors() + ",";
        dept.setParentId(parent == null ? ROOT_PARENT_ID : parent.getId());
        dept.setAncestors(parentAncestors + (parent == null ? ROOT_PARENT_ID : parent.getId()));
        dept.setCreateBy(operatorId);
        deptMapper.insert(dept);

        log.info("新增部门 id={} name={} parent={} op={}",
                dept.getId(), dept.getDeptName(), dept.getParentId(), operatorId);
        return dept.getId();
    }

    /**
     * 修改部门（含移动：自身与子孙的 ancestors 一起重算）
     *
     * @param id         部门 ID
     * @param req        部门信息
     * @param operatorId 操作人
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, DeptRequest req, Long operatorId) {
        SysDept origin = requireDept(id);
        if (req.getParentId() != null && req.getParentId().equals(id)) {
            throw new BizException(400, "上级部门不能是自己");
        }
        SysDept parent = requireParent(req.getParentId());

        String oldPrefix = origin.getAncestors() + ",";

        applyRequest(origin, req);
        origin.setParentId(parent == null ? ROOT_PARENT_ID : parent.getId());
        String parentAncestors = parent == null ? "" : parent.getAncestors() + ",";
        origin.setAncestors(parentAncestors + (parent == null ? ROOT_PARENT_ID : parent.getId()));
        origin.setUpdateBy(operatorId);
        deptMapper.updateById(origin);

        // 移动部门时子孙的祖级路径整体换前缀；没移动（前缀不变）时这条 UPDATE 影响 0 行，无害
        String newPrefix = origin.getAncestors() + ",";
        if (!oldPrefix.equals(newPrefix)) {
            deptMapper.updateChildAncestors(oldPrefix, newPrefix, id);
        }
        log.info("修改部门 id={} name={} parent={} op={}", id, origin.getDeptName(), origin.getParentId(), operatorId);
    }

    /**
     * 删除部门（逻辑删除）
     *
     * <p>两道前置校验：还有子部门不能删（否则树断掉）；还有在职用户不能删
     * （用户的 dept_id 会指向一个已删除的部门，页面显示成空白还查不到原因）。
     *
     * @param id         部门 ID
     * @param operatorId 操作人
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void remove(Long id, Long operatorId) {
        SysDept dept = requireDept(id);
        if (hasChildren(id)) {
            throw new BizException(400, "该部门下还有子部门，请先删除或移动子部门");
        }
        long users = deptMapper.countUsersByDept(id);
        if (users > 0) {
            throw new BizException(400, "该部门下还有 " + users + " 个用户，请先转移用户再删除");
        }
        deptMapper.deleteById(id);
        log.info("删除部门 id={} name={} op={}", id, dept.getDeptName(), operatorId);
    }

    // ------------------------------------------------------------------
    // 私有方法
    // ------------------------------------------------------------------

    /**
     * 校验上级部门：不存在 / 已停用 / 已删除都不行
     *
     * @param parentId 上级 ID，null 或 0 表示挂到根
     * @return 上级部门；挂根时返回 null
     */
    private SysDept requireParent(Long parentId) {
        if (parentId == null || parentId == ROOT_PARENT_ID) {
            return null;
        }
        SysDept parent = deptMapper.selectById(parentId);
        if (parent == null || parent.getDeleted() != null && parent.getDeleted() == 1) {
            throw new BizException(400, "上级部门不存在或已被删除");
        }
        if (parent.getStatus() != null && parent.getStatus() != STATUS_ENABLED) {
            throw new BizException(400, "上级部门已停用，不能在其下新建部门");
        }
        return parent;
    }

    /**
     * 取部门或抛 404
     *
     * @param id 部门 ID
     * @return 部门实体
     */
    private SysDept requireDept(Long id) {
        SysDept dept = deptMapper.selectById(id);
        if (dept == null || (dept.getDeleted() != null && dept.getDeleted() == 1)) {
            throw new BizException(404, "部门不存在或已被删除");
        }
        return dept;
    }

    /**
     * 是否还有未删除的子部门
     *
     * @param id 部门 ID
     * @return true = 有
     */
    private boolean hasChildren(Long id) {
        return deptMapper.selectAllDepts().stream().anyMatch(d -> id.equals(d.getParentId()));
    }

    /**
     * 把请求字段搬到实体（不含 parentId / ancestors，它们有专门逻辑）
     *
     * @param dept 目标实体
     * @param req  请求
     */
    private void applyRequest(SysDept dept, DeptRequest req) {
        dept.setDeptName(req.getDeptName().trim());
        dept.setLeader(StringUtils.hasText(req.getLeader()) ? req.getLeader().trim() : null);
        dept.setPhone(StringUtils.hasText(req.getPhone()) ? req.getPhone().trim() : null);
        dept.setEmail(StringUtils.hasText(req.getEmail()) ? req.getEmail().trim() : null);
        dept.setSort(req.getSort() == null ? 0 : req.getSort());
        dept.setStatus(req.getStatus() == null ? STATUS_ENABLED : req.getStatus());
    }

    /**
     * 实体转树节点
     *
     * @param dept 实体
     * @return 树节点
     */
    private DeptNodeVO toNode(SysDept dept) {
        DeptNodeVO node = new DeptNodeVO();
        node.setId(dept.getId());
        node.setParentId(dept.getParentId());
        node.setDeptName(dept.getDeptName());
        node.setLeader(dept.getLeader());
        node.setPhone(dept.getPhone());
        node.setEmail(dept.getEmail());
        node.setSort(dept.getSort());
        node.setStatus(dept.getStatus());
        return node;
    }
}
