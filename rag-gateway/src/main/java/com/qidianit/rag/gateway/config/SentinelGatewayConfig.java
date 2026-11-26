package com.qidianit.rag.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.SentinelGatewayConstants;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiDefinition;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPathPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.ApiPredicateItem;
import com.alibaba.csp.sentinel.adapter.gateway.common.api.GatewayApiDefinitionManager;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Configuration;

import java.util.HashSet;
import java.util.Set;

/**
 * 网关限流配置（代码版起点，后续可切 Sentinel 控制台动态下发）
 *
 * @author 戴着假发的程序员
 */
@Configuration
public class SentinelGatewayConfig {

    @PostConstruct
    public void init() {
        // 定义 API 分组：/api/ai/** 前缀匹配
        Set<ApiDefinition> definitions = new HashSet<>();
        Set<ApiPredicateItem> predicates = new HashSet<>();
        predicates.add(new ApiPathPredicateItem()
                .setPattern("/api/ai/**")
                .setMatchStrategy(SentinelGatewayConstants.URL_MATCH_STRATEGY_PREFIX));
        definitions.add(new ApiDefinition("ai-api").setPredicateItems(predicates));
        GatewayApiDefinitionManager.loadApiDefinitions(definitions);

        // 限流规则：ai-api 每秒最多 5 个请求
        //
        // resourceMode 必须显式设为 CUSTOM_API_NAME：GatewayFlowRule 默认是
        // RESOURCE_MODE_ROUTE_ID，会把 "ai-api" 当路由 ID 去匹配，而路由 ID 里
        // 根本没有这个名字——规则挂不上，限流形同虚设。这是"不报错的错"。
        Set<GatewayFlowRule> rules = new HashSet<>();
        GatewayFlowRule aiRule = new GatewayFlowRule("ai-api");
        aiRule.setResourceMode(SentinelGatewayConstants.RESOURCE_MODE_CUSTOM_API_NAME);
        aiRule.setCount(5);
        aiRule.setIntervalSec(1);
        rules.add(aiRule);
        GatewayRuleManager.loadRules(rules);
    }
}
