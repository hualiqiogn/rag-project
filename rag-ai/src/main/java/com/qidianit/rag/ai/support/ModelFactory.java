package com.qidianit.rag.ai.support;

import com.alibaba.cloud.ai.dashscope.api.DashScopeApi;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatModel;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.alibaba.cloud.ai.dashscope.embedding.DashScopeEmbeddingModel;
import com.alibaba.cloud.ai.dashscope.embedding.DashScopeEmbeddingOptions;
import com.qidianit.rag.ai.entity.AiModel;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.util.AesGcmUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.ollama.api.OllamaEmbeddingOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * 模型工厂：给一行 ai_model 配置，还一个能直接调用的模型对象。
 *
 * <p><b>职责边界</b>：只负责"按配置造对象"。选哪个模型是路由层的事，
 * 记账是网关层的事，这里一概不管。
 *
 * <p><b>三套协议覆盖所有常见厂商</b>：
 * <ol>
 *   <li>{@code dashscope}（阿里百炼）→ DashScope 原生 SDK；</li>
 *   <li>{@code ollama}（本地部署）→ Ollama 原生 SDK；</li>
 *   <li>其余（openai / deepseek / moonshot / 任意兼容厂商）→ OpenAI 协议。</li>
 * </ol>
 *
 * <p><b>为什么默认落到 OpenAI 协议而不是报"不支持的厂商"</b>：provider 是自由文本，
 * 现实中"兼容 OpenAI"的厂商远多于不兼容的。与其让用户对着"暂不支持 moonshot"发懵，
 * 不如按兼容协议发一次请求——通就通；不通时对方返回的 401/404 也比我们自己的报错
 * 更有诊断价值。
 *
 * <p><b>为什么必须缓存</b>：每个模型对象内部都持有 RestClient，每次问答 new 一个
 * 等于把连接池废掉，光握手就多几十毫秒。
 *
 * <p><b>缓存键为什么带指纹</b>：只按 id 缓存的话，页面改了地址 / Key / 参数，
 * 工厂还在用旧对象，表现出来就是"配置改了但没生效"——这类问题极难排查。
 * 这里把影响调用结果的字段拼成指纹，指纹变了就重建，调用方不必记得调 evict。
 *
 * @author 戴着假发的程序员
 */
@Component
public class ModelFactory {

    private static final Logger log = LoggerFactory.getLogger(ModelFactory.class);

    /** 三套协议的标识 */
    private static final String PROTOCOL_DASHSCOPE = "dashscope";
    private static final String PROTOCOL_OLLAMA = "ollama";
    private static final String PROTOCOL_OPENAI = "openai";

    /** 各家的默认地址：库里 baseUrl 留空时用，省一次"为什么点不动"的排查 */
    private static final String DEFAULT_DASHSCOPE_COMPATIBLE_BASE = "https://dashscope.aliyuncs.com/compatible-mode";
    private static final String DEFAULT_OLLAMA_BASE = "http://localhost:11434";
    private static final String DEFAULT_OPENAI_BASE = "https://api.openai.com";

    /** 库里没填时的默认生成参数：0.7 是问答场景的常用折中值 */
    private static final double DEFAULT_TEMPERATURE = 0.7;

    /** 默认最大输出：2048 足够一次问答，再长通常是模型在跑偏 */
    private static final int DEFAULT_MAX_TOKENS = 2048;

    /** baseUrl 里出现这个片段，说明用户要的是兼容协议而不是原生 SDK */
    private static final String COMPATIBLE_MODE_FLAG = "compatible-mode";

    /** OpenAI 协议由 OpenAiApi 自己拼 /v1，baseUrl 尾部不能再带一次 */
    private static final String V1_SUFFIX = "/v1";

    private final Map<Long, Cached<ChatModel>> chatCache = new ConcurrentHashMap<>();

    private final Map<Long, Cached<EmbeddingModel>> embeddingCache = new ConcurrentHashMap<>();

    private final Map<Long, Cached<RestClient>> rerankCache = new ConcurrentHashMap<>();

    /** DashScope rerank 接口的默认地址（rerank 只有 DashScope 系有 HTTP 接口） */
    private static final String DEFAULT_RERANK_BASE = "https://dashscope.aliyuncs.com";

    /** AES-GCM 的 Base64 密钥，从 Nacos 注入；库里 api_key 是密文，只有这里解密 */
    @Value("${rag.crypto.aes-key:}")
    private String cryptoKey;

    // ------------------------------------------------------------------ 对外

    /**
     * 构建（或复用）对话模型
     *
     * @param model 模型配置
     * @return 可直接 call 的 ChatModel
     */
    public ChatModel chatModel(AiModel model) {
        return cached(chatCache, model, this::buildChat, "对话");
    }

    /**
     * 构建（或复用）向量模型
     *
     * @param model 模型配置
     * @return 可直接 embed 的 EmbeddingModel
     */
    public EmbeddingModel embeddingModel(AiModel model) {
        return cached(embeddingCache, model, this::buildEmbedding, "向量");
    }

    /**
     * 构建（或复用）rerank 接口的 REST 客户端
     *
     * <p>rerank 没有统一的 Java 抽象（Spring AI 不提供，各厂商接口也不兼容），
     * 所以这里不造"RerankModel"对象，只给一个带好地址与鉴权头的 RestClient，
     * 请求体怎么拼是 {@code RerankService} 的事。
     *
     * @param model 模型配置（provider 目前只支持 dashscope 系）
     * @return 已带 Authorization 头的 REST 客户端
     */
    public RestClient rerankRestClient(AiModel model) {
        return cached(rerankCache, model, this::buildRerankClient, "重排");
    }

    /**
     * 清除单个模型的缓存
     *
     * <p>指纹机制能保证正确性，这里主要是尽早释放旧连接池——
     * 改了地址之后旧 RestClient 已经没人用了，留着占内存。
     *
     * @param modelId 模型主键
     */
    public void evict(Long modelId) {
        if (modelId == null) {
            return;
        }
        chatCache.remove(modelId);
        embeddingCache.remove(modelId);
        rerankCache.remove(modelId);
        log.info("模型缓存已清除 modelId={}", modelId);
    }

    // ------------------------------------------------------------------ 缓存

    /**
     * 缓存项：指纹 + 模型对象
     *
     * <p>record 只读，天然线程安全；不用 DTO 是因为它就活在这个类里，
     * 没有第二个消费者。
     */
    private record Cached<T>(String fingerprint, T model) {
    }

    /**
     * 带指纹的缓存读写
     *
     * @param cache   缓存容器
     * @param model   配置
     * @param builder 构建函数
     * @param kind    种类（日志用）
     * @param <T>     模型类型
     * @return 模型对象
     */
    private <T> T cached(Map<Long, Cached<T>> cache, AiModel model,
                         Function<AiModel, T> builder, String kind) {
        if (model == null || model.getId() == null) {
            // 没有 id 就缓存不了，也用不出去。直接说清楚，别等 NullPointerException
            throw new BizException(400, "模型配置缺少 id，无法构建" + kind + "模型");
        }
        String fingerprint = fingerprint(model);
        Cached<T> hit = cache.get(model.getId());
        if (hit != null && hit.fingerprint().equals(fingerprint)) {
            return hit.model();
        }
        T built = builder.apply(model);
        cache.put(model.getId(), new Cached<>(fingerprint, built));
        log.info("构建{}模型 id={} code={} provider={} protocol={}",
                kind, model.getId(), model.getModelCode(), model.getProvider(), protocolOf(model));
        return built;
    }

    /**
     * 指纹 = 所有影响调用结果的字段
     *
     * <p>不含 modelName / remark / sort 这类纯展示字段：
     * 改个备注就重建连接池属于白白折腾。
     *
     * @param model 模型配置
     * @return 指纹字符串
     */
    private String fingerprint(AiModel model) {
        return String.join("|",
                nvl(model.getModelCode()),
                nvl(model.getProvider()),
                nvl(model.getBaseUrl()),
                nvl(model.getApiKey()),
                str(model.getDimension()),
                str(model.getTemperature()),
                str(model.getTopP()),
                str(model.getMaxTokens()));
    }

    // ------------------------------------------------------------------ 对话模型

    /**
     * 按协议构建对话模型
     *
     * @param model 模型配置
     * @return ChatModel
     */
    private ChatModel buildChat(AiModel model) {
        return switch (protocolOf(model)) {
            case PROTOCOL_DASHSCOPE -> dashscopeChat(model);
            case PROTOCOL_OLLAMA -> ollamaChat(model);
            default -> openAiChat(model);
        };
    }

    /**
     * DashScope 原生对话模型
     *
     * @param model 模型配置
     * @return ChatModel
     */
    private ChatModel dashscopeChat(AiModel model) {
        var options = DashScopeChatOptions.builder()
                .model(model.getModelCode())
                .temperature(temperature(model))
                .maxToken(maxTokens(model));
        if (model.getTopP() != null) {
            options.topP(model.getTopP().doubleValue());
        }
        return DashScopeChatModel.builder()
                .dashScopeApi(dashscopeApi(model))
                .defaultOptions(options.build())
                .build();
    }

    /**
     * Ollama 本地对话模型
     *
     * @param model 模型配置
     * @return ChatModel
     */
    private ChatModel ollamaChat(AiModel model) {
        OllamaChatOptions options = OllamaChatOptions.builder()
                .model(model.getModelCode())
                .temperature(temperature(model))
                // Ollama 的"最大输出"叫 numPredict，对应 OpenAI 的 max_tokens
                .numPredict(maxTokens(model))
                .build();
        return OllamaChatModel.builder()
                .ollamaApi(ollamaApi(model))
                .defaultOptions(options)
                .build();
    }

    /**
     * OpenAI 兼容协议对话模型（DeepSeek、Moonshot、兼容模式的 DashScope 都走这里）
     *
     * @param model 模型配置
     * @return ChatModel
     */
    private ChatModel openAiChat(AiModel model) {
        OpenAiChatOptions.Builder builder = OpenAiChatOptions.builder()
                .model(model.getModelCode())
                .temperature(temperature(model))
                .maxTokens(maxTokens(model));
        if (model.getTopP() != null) {
            builder.topP(model.getTopP().doubleValue());
        }
        return OpenAiChatModel.builder()
                .openAiApi(openAiApi(model))
                .defaultOptions(builder.build())
                .build();
    }

    // ------------------------------------------------------------------ 向量模型

    /**
     * 按协议构建向量模型
     *
     * @param model 模型配置
     * @return EmbeddingModel
     */
    private EmbeddingModel buildEmbedding(AiModel model) {
        return switch (protocolOf(model)) {
            case PROTOCOL_DASHSCOPE -> dashscopeEmbedding(model);
            case PROTOCOL_OLLAMA -> ollamaEmbedding(model);
            default -> openAiEmbedding(model);
        };
    }

    /**
     * DashScope 原生向量模型
     *
     * @param model 模型配置
     * @return EmbeddingModel
     */
    private EmbeddingModel dashscopeEmbedding(AiModel model) {
        DashScopeEmbeddingOptions options = DashScopeEmbeddingOptions.builder()
                .model(model.getModelCode())
                .dimensions(model.getDimension())
                .build();
        return new DashScopeEmbeddingModel(dashscopeApi(model), MetadataMode.EMBED, options);
    }

    /**
     * Ollama 向量模型
     *
     * <p>不传 dimensions：Ollama 的 /api/embed 没有这个参数，
     * 硬塞一个不认识的字段，不同版本有的忽略、有的直接 400。
     * 维度由模型自身决定（nomic-embed-text 768、bge-m3 1024），
     * 所以接知识库前必须先用"测试"按钮核对维度是否等于 vector 列的定义。
     *
     * @param model 模型配置
     * @return EmbeddingModel
     */
    private EmbeddingModel ollamaEmbedding(AiModel model) {
        OllamaEmbeddingOptions options = OllamaEmbeddingOptions.builder()
                .model(model.getModelCode())
                .build();
        return OllamaEmbeddingModel.builder()
                .ollamaApi(ollamaApi(model))
                .defaultOptions(options)
                .build();
    }

    /**
     * OpenAI 兼容协议向量模型
     *
     * @param model 模型配置
     * @return EmbeddingModel
     */
    private EmbeddingModel openAiEmbedding(AiModel model) {
        OpenAiEmbeddingOptions.Builder builder = OpenAiEmbeddingOptions.builder().model(model.getModelCode());
        if (model.getDimension() != null) {
            // text-embedding-3 系列与 DashScope 兼容模式都支持指定维度；
            // 不指定时用模型默认输出（1536/1024），可能和 kb_chunk 的 vector 列对不上
            builder.dimensions(model.getDimension());
        }
        return new OpenAiEmbeddingModel(openAiApi(model), MetadataMode.EMBED, builder.build());
    }

    // ------------------------------------------------------------------ 重排客户端

    /**
     * 构建 rerank 的 REST 客户端
     *
     * <p>接口固定为 {@code POST /api/v1/services/rerank/text-rerank/text-rerank}，
     * 模型名（gte-rerank-v2 / qwen3-rerank）由库里 modelCode 决定，
     * 端点变了不需要改代码。
     *
     * @param model 模型配置
     * @return REST 客户端
     */
    private RestClient buildRerankClient(AiModel model) {
        String base = StringUtils.hasText(model.getBaseUrl())
                ? trimTrailingSlash(model.getBaseUrl())
                : DEFAULT_RERANK_BASE;
        return RestClient.builder()
                .baseUrl(base)
                .defaultHeader("Authorization", "Bearer " + requireKey(model))
                .defaultHeader("Content-Type", "application/json")
                .build();
    }

    // ------------------------------------------------------------------ 协议判定与地址

    /**
     * provider 归一化
     *
     * <p>映射规则按"用户会在页面上怎么填"来定：阿里系可能填 aliyun / bailian / qwen，
     * 都算 dashscope；其余一律走 OpenAI 兼容协议。
     *
     * <p>特例：provider 填 dashscope 但 baseUrl 是 compatible-mode 地址——
     * 说明用户要的是兼容协议，这时还走 DashScope 原生 SDK 会 404，所以自动切换。
     *
     * @param model 模型配置
     * @return 协议标识
     */
    private String protocolOf(AiModel model) {
        String provider = model.getProvider() == null ? "" : model.getProvider().trim().toLowerCase(Locale.ROOT);
        if (!StringUtils.hasText(provider)) {
            throw new BizException(400, "模型 " + model.getModelCode() + " 没有配置 provider（dashscope/ollama/openai）");
        }
        boolean compatibleUrl = model.getBaseUrl() != null
                && model.getBaseUrl().toLowerCase(Locale.ROOT).contains(COMPATIBLE_MODE_FLAG);
        return switch (provider) {
            case "dashscope", "aliyun", "ali", "bailian", "qwen", "tongyi" ->
                    compatibleUrl ? PROTOCOL_OPENAI : PROTOCOL_DASHSCOPE;
            case "ollama", "lmstudio" -> PROTOCOL_OLLAMA;
            default -> PROTOCOL_OPENAI;
        };
    }

    /**
     * DashScope 原生客户端
     *
     * <p>baseUrl 为空时不调用 {@code baseUrl()}，让 SDK 用自己的默认地址。
     * {@code baseUrl(null)} 在不同版本里处理不一致，可能拼出 "null/api/v1/..."。
     *
     * @param model 模型配置
     * @return DashScopeApi
     */
    private DashScopeApi dashscopeApi(AiModel model) {
        DashScopeApi.Builder builder = DashScopeApi.builder().apiKey(requireKey(model));
        if (StringUtils.hasText(model.getBaseUrl())) {
            builder.baseUrl(trimTrailingSlash(model.getBaseUrl()));
        }
        return builder.build();
    }

    /**
     * Ollama 客户端（不需要 Key，本地服务）
     *
     * @param model 模型配置
     * @return OllamaApi
     */
    private OllamaApi ollamaApi(AiModel model) {
        return OllamaApi.builder()
                .baseUrl(baseUrl(model, DEFAULT_OLLAMA_BASE))
                .build();
    }

    /**
     * OpenAI 协议客户端
     *
     * <p>OpenAiApi 内部固定拼 {@code /v1/chat/completions}，
     * 所以用户填 {@code https://api.deepseek.com/v1} 时必须去掉尾巴上的 /v1，
     * 否则拼出 /v1/v1/chat/completions，报 404 且完全看不出原因。
     *
     * @param model 模型配置
     * @return OpenAiApi
     */
    private OpenAiApi openAiApi(AiModel model) {
        String base = baseUrl(model, defaultOpenAiBase(model));
        if (base.endsWith(V1_SUFFIX)) {
            base = base.substring(0, base.length() - V1_SUFFIX.length());
        }
        return OpenAiApi.builder()
                .baseUrl(base)
                .apiKey(requireKey(model))
                .build();
    }

    /**
     * OpenAI 协议的默认地址：阿里系走兼容模式，其余走官方
     *
     * @param model 模型配置
     * @return 默认地址
     */
    private String defaultOpenAiBase(AiModel model) {
        String provider = model.getProvider() == null ? "" : model.getProvider().trim().toLowerCase(Locale.ROOT);
        boolean dashscopeFamily = switch (provider) {
            case "dashscope", "aliyun", "ali", "bailian", "qwen", "tongyi" -> true;
            default -> false;
        };
        return dashscopeFamily ? DEFAULT_DASHSCOPE_COMPATIBLE_BASE : DEFAULT_OPENAI_BASE;
    }

    /**
     * 取地址：库里有就用库里的，没有就用默认
     *
     * @param model       模型配置
     * @param defaultBase 默认地址
     * @return 去掉尾部斜杠的地址
     */
    private String baseUrl(AiModel model, String defaultBase) {
        return StringUtils.hasText(model.getBaseUrl())
                ? trimTrailingSlash(model.getBaseUrl())
                : defaultBase;
    }

    /**
     * 去掉地址尾部多余的斜杠
     *
     * @param url 原始地址
     * @return 规范地址
     */
    private String trimTrailingSlash(String url) {
        String result = url.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    // ------------------------------------------------------------------ Key 与参数

    /**
     * 解密 API Key
     *
     * <p>解密失败不能笼统抛 500：换过 AES 密钥、密文被手工改过都会走到这里，
     * 用户看到"系统错误"根本不知道该重填 Key。明确提示重填，一步就能解决。
     *
     * @param model 模型配置
     * @return 明文 Key
     */
    private String requireKey(AiModel model) {
        if (!StringUtils.hasText(model.getApiKey())) {
            throw new BizException(400, "模型 " + model.getModelCode() + " 没有配置 API Key");
        }
        if (!StringUtils.hasText(cryptoKey)) {
            throw new BizException(500, "未配置 API Key 加密密钥 rag.crypto.aes-key，无法解密模型密钥");
        }
        try {
            return AesGcmUtil.decrypt(model.getApiKey(), cryptoKey);
        } catch (Exception e) {
            log.warn("模型 id={} 的 API Key 解密失败", model.getId(), e);
            throw new BizException(400, "模型 " + model.getModelCode()
                    + " 的 API Key 解密失败（AES 密钥可能变更过），请到模型管理页重新录入");
        }
    }

    /**
     * 取温度
     *
     * @param model 模型配置
     * @return 温度
     */
    private double temperature(AiModel model) {
        return model.getTemperature() == null ? DEFAULT_TEMPERATURE : model.getTemperature().doubleValue();
    }

    /**
     * 取最大输出 token
     *
     * @param model 模型配置
     * @return 最大输出 token
     */
    private int maxTokens(AiModel model) {
        return model.getMaxTokens() == null ? DEFAULT_MAX_TOKENS : model.getMaxTokens();
    }

    /**
     * null 转空串（拼指纹用）
     *
     * @param text 原值
     * @return 非 null 字符串
     */
    private String nvl(String text) {
        return text == null ? "" : text;
    }

    /**
     * 任意对象转字符串（拼指纹用）
     *
     * @param value 原值
     * @return 非 null 字符串
     */
    private String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
