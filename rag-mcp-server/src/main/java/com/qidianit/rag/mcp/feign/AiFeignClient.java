package com.qidianit.rag.mcp.feign;

import com.qidianit.rag.common.result.R;
import com.qidianit.rag.mcp.feign.dto.RetrieveRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * rag-ai 内部接口客户端（全项目唯一的服务间调用）
 *
 * <p><b>为什么用 url 直连而不是服务名</b>：检索接口是内部接口，
 * 不经过网关（网关只对外的浏览器流量做 JWT 鉴权，MCP 调用没有用户态）。
 * url 直连省掉了 loadbalancer 依赖；生产多实例时把地址配成
 * Nacos 侧的 vip / k8s service 即可，Feign 的接口层不用动。
 *
 * <p><b>超时与重试在 yml 里配</b>：feign.client.config 挂配置中心，
 * 改超时不用发版。重试只对"连接失败"生效（Retryer 只重试 IOException），
 * 业务 4xx/5xx 不重试——检索是只读操作，但 500 重试大概率还是 500，
 * 反而把响应时间翻倍。
 *
 * @author 戴着假发的程序员
 */
@FeignClient(name = "rag-ai",
        url = "${rag.ai.base-url:http://localhost:8083}",
        configuration = AiFeignConfig.class)
public interface AiFeignClient {

    /**
     * 知识库检索（MCP 工具的数据源）
     *
     * @param internalKey 内部密钥（与 rag-ai 的 rag.internal.key 一致）
     * @param request     检索入参
     * @return 统一返回结构，data 为精简块列表
     */
    @PostMapping("/ai/internal/retrieve")
    R<RetrieveRequest.RetrieveResult> retrieve(@RequestHeader("X-Internal-Key") String internalKey,
                                               @RequestBody RetrieveRequest request);
}
