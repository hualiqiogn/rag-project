package com.qidianit.rag.auth.service.impl;

import com.qidianit.rag.auth.mapper.SysDeptMapper;
import com.qidianit.rag.auth.service.DeptService;
import com.qidianit.rag.auth.vo.DeptVO;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 部门服务实现
 *
 * <p>目前就是个透传，但这个类不是多余的：
 * 将来部门要过滤成"我授权范围内的部门"（数据权限）时，
 * 只需改这里，Controller 和其它 Service 一行都不用动。
 *
 * @author 戴着假发的程序员
 */
@Service
public class DeptServiceImpl implements DeptService {

    private final SysDeptMapper deptMapper;

    public DeptServiceImpl(SysDeptMapper deptMapper) {
        this.deptMapper = deptMapper;
    }

    @Override
    public List<DeptVO> listEnabled() {
        return deptMapper.selectEnabled();
    }
}
