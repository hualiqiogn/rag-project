package com.qidianit.rag.auth.aspect;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qidianit.rag.auth.annotation.OperLog;
import com.qidianit.rag.auth.entity.SysOperLog;
import com.qidianit.rag.auth.service.SysLogService;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Set;

/**
 * 操作日志切面：拦截所有 {@code @OperLog} 标注的方法，自动落 {@code sys_oper_log}
 *
 * <p>三条铁律：
 * <ul>
 *   <li><b>入参必脱敏</b>——password / apiKey 这类字段原样入日志，
 *       日志表就成了密码泄露点；脱敏做在序列化之后按字段名替换。</li>
 *   <li><b>成败都记</b>——@Around 包住 proceed，异常时记 oper_status=1 + 错误信息
 *       再原样抛出，审计要看的恰恰是失败的操作。</li>
 *   <li><b>旁路不碰主路</b>——切面内部任何异常（序列化失败、落库失败）都吞掉，
 *       只留一行 warn，业务该怎么返回还怎么返回。</li>
 * </ul>
 *
 * @author 戴着假发的程序员
 */
@Aspect
@Component
public class OperLogAspect {

    private static final Logger log = LoggerFactory.getLogger(OperLogAspect.class);

    /** 必须脱敏的字段名：命中即把值替换为 *** */
    private static final Set<String> SENSITIVE_FIELDS = Set.of(
            "password", "oldpassword", "newpassword", "confirmpassword",
            "apikey", "secret", "token", "aeskey");

    /** 结果/入参的截断长度：json_result 列是 TEXT，但超长结果没有审计价值 */
    private static final int LOG_TRUNCATE_LENGTH = 2000;

    /** 成功状态 */
    private static final int STATUS_SUCCESS = 0;

    /** 失败状态 */
    private static final int STATUS_FAIL = 1;

    private final SysLogService sysLogService;

    private final ObjectMapper objectMapper;

    public OperLogAspect(SysLogService sysLogService, ObjectMapper objectMapper) {
        this.sysLogService = sysLogService;
        this.objectMapper = objectMapper;
    }

    /**
     * 环绕通知：方法执行后（成功或异常）写一条操作日志
     *
     * @param joinPoint 切入点
     * @param operLog   注解内容
     * @return 业务返回值（原样透传）
     * @throws Throwable 业务异常（原样抛出，切面不改变异常语义）
     */
    @Around("@annotation(operLog)")
    public Object around(ProceedingJoinPoint joinPoint, OperLog operLog) throws Throwable {
        long start = System.currentTimeMillis();
        try {
            Object result = joinPoint.proceed();
            saveLog(joinPoint, operLog, STATUS_SUCCESS, null, System.currentTimeMillis() - start);
            return result;
        } catch (Throwable e) {
            saveLog(joinPoint, operLog, STATUS_FAIL, e.getMessage(), System.currentTimeMillis() - start);
            throw e;
        }
    }

    /**
     * 组装并落库一条操作日志
     *
     * @param joinPoint 切入点
     * @param operLog   注解
     * @param status    0 成功 1 失败
     * @param errorMsg  失败原因（成功为 null）
     * @param costTime  耗时毫秒
     */
    private void saveLog(ProceedingJoinPoint joinPoint, OperLog operLog,
                         int status, String errorMsg, long costTime) {
        try {
            SysOperLog entity = new SysOperLog();
            entity.setTitle(operLog.value());
            entity.setBusinessType(operLog.businessType().getCode());
            entity.setMethod(joinPoint.getSignature().toShortString());

            HttpServletRequest request = currentRequest();
            if (request != null) {
                entity.setRequestMethod(request.getMethod());
                entity.setOperUrl(request.getRequestURI());
                entity.setOperIp(clientIp(request));
                String userId = request.getHeader("X-User-Id");
                String username = request.getHeader("X-Username");
                if (userId != null && !userId.isBlank()) {
                    try {
                        entity.setOperUserId(Long.valueOf(userId));
                    } catch (NumberFormatException ignore) {
                        // 头异常时不阻塞日志，只少一个字段
                    }
                }
                entity.setOperName(username);
                entity.setOperParam(truncate(toMaskedJson(joinPoint.getArgs())));
            } else {
                entity.setOperParam(truncate(toMaskedJson(joinPoint.getArgs())));
            }

            entity.setOperStatus(status);
            entity.setErrorMsg(truncate(errorMsg));
            entity.setCostTime(costTime);
            sysLogService.recordOper(entity);
        } catch (Exception e) {
            // 切面里任何一步失败都不能影响业务返回，吞掉并告警
            log.warn("操作日志记录失败：title={}", operLog.value(), e);
        }
    }

    /**
     * 取当前请求（非 Web 线程/定时任务里为 null）
     *
     * @return 当前请求，可为 null
     */
    private HttpServletRequest currentRequest() {
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        return attrs == null ? null : attrs.getRequest();
    }

    /**
     * 参数序列化 + 脱敏
     *
     * @param args 方法入参
     * @return 脱敏后的 JSON 文本；序列化失败时降级为参数类型列表
     */
    private String toMaskedJson(Object[] args) {
        if (args == null || args.length == 0) {
            return "[]";
        }
        try {
            Object[] cleaned = Arrays.stream(args)
                    .map(arg -> arg instanceof MultipartFile ? arg.getClass().getSimpleName() : arg)
                    .toArray();
            JsonNode node = objectMapper.readTree(objectMapper.writeValueAsString(cleaned));
            mask(node);
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            // 参数里可能有不可 JSON 化的对象：降级为类型列表，日志仍然有线索
            StringBuilder sb = new StringBuilder("[");
            for (Object arg : args) {
                sb.append(arg == null ? "null" : arg.getClass().getSimpleName()).append(',');
            }
            return sb.append(']').toString();
        }
    }

    /**
     * 递归脱敏：命中敏感字段名的值替换为 ***
     *
     * @param node JSON 节点
     */
    private void mask(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            obj.fieldNames().forEachRemaining(field -> {
                JsonNode child = obj.get(field);
                if (SENSITIVE_FIELDS.contains(field.toLowerCase())) {
                    obj.put(field, "***");
                } else {
                    mask(child);
                }
            });
        } else if (node instanceof ArrayNode arr) {
            arr.forEach(this::mask);
        }
    }

    /**
     * 取客户端 IP（经网关后取 X-Forwarded-For 第一段）
     *
     * @param request 当前请求
     * @return 客户端 IP
     */
    private String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /**
     * 截断超长文本
     *
     * @param text 原始文本
     * @return 截断后的文本
     */
    private String truncate(String text) {
        if (text == null || text.length() <= LOG_TRUNCATE_LENGTH) {
            return text;
        }
        return text.substring(0, LOG_TRUNCATE_LENGTH);
    }
}
