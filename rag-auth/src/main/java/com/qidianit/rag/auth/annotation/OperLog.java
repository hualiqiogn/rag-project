package com.qidianit.rag.auth.annotation;

import com.qidianit.rag.auth.enums.OperTypeEnum;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 操作日志埋点注解：标在写操作的方法上，AOP 切面自动落 {@code sys_oper_log}
 *
 * <p>只标写操作（增删改 / 发布 / 分配等），查询不标——查询量大且审计价值低，
 * 全埋的话日志表增长速度远超价值。
 *
 * <p>为什么是注解 + 切面而不是每个方法里手写 record()：
 * 日志是横切关注点，手写必然有人忘、有人写错位置（记在事务里、记在抛异常前）。
 * 切面统一在方法返回/抛出后记录，成功失败都能记，埋点方式不可能再漂移。
 *
 * @author 戴着假发的程序员
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface OperLog {

    /**
     * 动作标题，给管理员看的人话，如「新增用户」「重置密码」
     *
     * @return 标题
     */
    String value();

    /**
     * 业务动作类型
     *
     * @return 类型枚举
     */
    OperTypeEnum businessType() default OperTypeEnum.OTHER;
}
