package com.qidianit.rag.ai.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.ai.dto.ModelRequest;
import com.qidianit.rag.ai.entity.AiModel;
import com.qidianit.rag.ai.enums.ModelTypeEnum;
import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.mapper.AiModelMapper;
import com.qidianit.rag.ai.mapper.AiModelSceneMapper;
import com.qidianit.rag.ai.service.ModelManageService;
import com.qidianit.rag.ai.support.ModelFactory;
import com.qidianit.rag.ai.vo.ModelOptionVO;
import com.qidianit.rag.ai.vo.ModelTestVO;
import com.qidianit.rag.ai.vo.ModelVO;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.util.AesGcmUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 大模型管理实现
 *
 * <p><b>加密只发生在这一层</b>：入库前加密、出库后解密打码，实体里存的一直是密文。
 * 这样即使某天有人 {@code log.info("{}", model)} 把实体打出来，泄露的也只是密文。
 *
 * <p><b>is_default 必须在事务里"先清后置"</b>：表里没有、也没法有"同类型唯一"
 * 的唯一索引（对话和向量各要一个默认，两者并存），只能由应用保证。
 * 少了 clearDefault 那一步，就会出现两个默认——不报错，只会在路由时随机挑一个，
 * 表现为"明明设了默认，有时候却用了别的模型"。
 *
 * @author 戴着假发的程序员
 */
@Service
public class ModelManageServiceImpl implements ModelManageService {

    private static final Logger log = LoggerFactory.getLogger(ModelManageServiceImpl.class);

    /** 单页上限：与 MyBatis-Plus 分页插件配的 maxLimit 保持一致 */
    private static final long MAX_PAGE_SIZE = 200;

    /** 状态：0 启用 */
    private static final int STATUS_ENABLED = 0;

    /** 不是默认 */
    private static final int NOT_DEFAULT = 0;

    /** 是默认 */
    private static final int IS_DEFAULT = 1;

    /** 连通性测试的提问：越短越好，测试的是"通不通"，不是"答得好不好" */
    private static final String TEST_QUESTION = "你好，请只回复四个字：连通成功";

    /** 测试结果回显的最大长度：供应商的报错可能很长，弹窗里放不下 */
    private static final int MAX_TEST_MESSAGE = 300;

    private final AiModelMapper modelMapper;

    private final AiModelSceneMapper sceneMapper;

    private final ModelFactory modelFactory;

    /**
     * AES-GCM 的 Base64 密钥，从 Nacos / 环境变量注入
     *
     * <p>没给默认值是对的：给一个写死在代码里的默认 Key 等于没加密——
     * 谁拿到源码谁就能解库里的密文。缺配置时在加解密处报一句人话，
     * 而不是让所有接口在启动期就起不来。
     */
    @Value("${rag.crypto.aes-key:}")
    private String aesKey;

    public ModelManageServiceImpl(AiModelMapper modelMapper,
                                  AiModelSceneMapper sceneMapper,
                                  ModelFactory modelFactory) {
        this.modelMapper = modelMapper;
        this.sceneMapper = sceneMapper;
        this.modelFactory = modelFactory;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    @Override
    public Page<ModelVO> page(long pageNum, long pageSize, Integer modelType, String keyword) {
        long num = Math.max(pageNum, 1);
        long size = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        if (modelType != null && ModelTypeEnum.of(modelType) == null) {
            throw new BizException(400, "模型类型只能是 1 对话 / 2 向量 / 3 重排");
        }
        String kw = StringUtils.hasText(keyword) ? keyword.trim() : null;

        Page<AiModel> entityPage = modelMapper.selectEntityPage(new Page<>(num, size), modelType, kw);
        Page<ModelVO> voPage = new Page<>(entityPage.getCurrent(), entityPage.getSize(), entityPage.getTotal());
        List<ModelVO> rows = new ArrayList<>(entityPage.getRecords().size());
        for (AiModel model : entityPage.getRecords()) {
            rows.add(toVo(model));
        }
        voPage.setRecords(rows);
        return voPage;
    }

    @Override
    public List<ModelOptionVO> options(Integer modelType) {
        if (modelType != null && ModelTypeEnum.of(modelType) == null) {
            throw new BizException(400, "模型类型只能是 1 对话 / 2 向量 / 3 重排");
        }
        return modelMapper.listOptions(modelType);
    }

    // ------------------------------------------------------------------
    // 写入
    // ------------------------------------------------------------------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(ModelRequest request) {
        validateType(request.getModelType());
        if (!StringUtils.hasText(request.getApiKey())) {
            throw new BizException(400, "新增模型必须填写 API Key");
        }
        String provider = request.getProvider().trim();
        String modelCode = request.getModelCode().trim();
        AiModel exist = modelMapper.getByCode(provider, modelCode, request.getModelType(), null);
        if (exist != null) {
            throw new BizException(409, "同厂商下已存在编码为 " + modelCode + " 的同类模型");
        }

        AiModel model = new AiModel();
        model.setModelName(request.getModelName().trim());
        model.setModelCode(modelCode);
        model.setProvider(provider);
        model.setModelType(request.getModelType());
        model.setBaseUrl(trimToNull(request.getBaseUrl()));
        model.setApiKey(encrypt(request.getApiKey().trim()));
        model.setDimension(request.getDimension());
        model.setTemperature(request.getTemperature());
        model.setTopP(request.getTopP());
        model.setMaxTokens(request.getMaxTokens());
        model.setIsDefault(NOT_DEFAULT);
        model.setStatus(request.getStatus() == null ? STATUS_ENABLED : request.getStatus());
        model.setSort(0);
        model.setRemark(trimToNull(request.getRemark()));
        model.setDeleted(0);
        model.setCreateBy(UserContext.getUserId());
        modelMapper.insert(model);

        if (isDefaultRequested(request.getIsDefault())) {
            switchDefault(model.getId(), model.getModelType());
        }
        log.info("新增模型 id={} code={} provider={} type={}",
                model.getId(), model.getModelCode(), model.getProvider(), model.getModelType());
        return model.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ModelRequest request) {
        if (request.getId() == null) {
            throw new BizException(400, "缺少模型 id");
        }
        validateType(request.getModelType());
        AiModel old = modelMapper.getById(request.getId());
        if (old == null) {
            throw new BizException(404, "模型不存在或已删除");
        }
        String provider = request.getProvider().trim();
        String modelCode = request.getModelCode().trim();
        AiModel exist = modelMapper.getByCode(provider, modelCode, request.getModelType(), request.getId());
        if (exist != null) {
            throw new BizException(409, "同厂商下已存在编码为 " + modelCode + " 的同类模型");
        }

        AiModel model = new AiModel();
        model.setId(old.getId());
        model.setModelName(request.getModelName().trim());
        model.setModelCode(modelCode);
        model.setProvider(provider);
        model.setModelType(request.getModelType());
        model.setBaseUrl(trimToNull(request.getBaseUrl()));
        // 留空表示"保持原值"：编辑弹窗回填时 Key 框本来就是空的，
        // 如果这里无脑覆盖，用户改个温度就会把 Key 抹掉，且不报错
        if (StringUtils.hasText(request.getApiKey())) {
            model.setApiKey(encrypt(request.getApiKey().trim()));
        }
        model.setDimension(request.getDimension());
        model.setTemperature(request.getTemperature());
        model.setTopP(request.getTopP());
        model.setMaxTokens(request.getMaxTokens());
        model.setStatus(request.getStatus());
        model.setRemark(trimToNull(request.getRemark()));
        model.setUpdateBy(UserContext.getUserId());
        modelMapper.updateById(model);

        // 默认标记单独处理：updateById 传 null 不会更新该列，
        // 所以"取消默认"没法靠它表达，只能显式清一次
        if (isDefaultRequested(request.getIsDefault())) {
            switchDefault(old.getId(), model.getModelType());
        } else if (Integer.valueOf(IS_DEFAULT).equals(old.getIsDefault())) {
            modelMapper.clearDefault(old.getModelType());
        }

        modelFactory.evict(old.getId());
        log.info("修改模型 id={} code={}", old.getId(), modelCode);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void remove(Long id) {
        AiModel old = modelMapper.getById(id);
        if (old == null) {
            throw new BizException(404, "模型不存在或已删除");
        }
        int bound = sceneMapper.countByModel(id);
        if (bound > 0) {
            throw new BizException(409, "该模型还被 " + bound + " 个场景引用，请先在场景配置里解绑");
        }
        modelMapper.removeById(id, UserContext.getUserId());
        modelFactory.evict(id);
        log.info("删除模型 id={} code={}", id, old.getModelCode());
    }

    // ------------------------------------------------------------------
    // 连通性测试
    // ------------------------------------------------------------------

    @Override
    public ModelTestVO test(Long id) {
        AiModel model = modelMapper.getById(id);
        if (model == null) {
            throw new BizException(404, "模型不存在或已删除");
        }
        ModelTestVO result = new ModelTestVO();
        result.setModelCode(model.getModelCode());
        long start = System.currentTimeMillis();
        try {
            ModelTypeEnum type = ModelTypeEnum.of(model.getModelType());
            if (type == ModelTypeEnum.EMBEDDING) {
                EmbeddingModel embeddingModel = modelFactory.embeddingModel(model);
                float[] vector = embeddingModel.embed("连通性测试");
                result.setSuccess(true);
                result.setMessage("向量化成功，实际维度 " + vector.length
                        + (model.getDimension() == null ? "" : "，配置维度 " + model.getDimension()));
            } else if (type == ModelTypeEnum.RERANK) {
                // 重排模型没有统一的"测试"语义（各家入参不同），硬测只会给出误判
                result.setSuccess(false);
                result.setMessage("重排模型暂不支持连通性测试，接入重排链路后由检索页验收");
            } else {
                ChatModel chatModel = modelFactory.chatModel(model);
                ChatResponse response = chatModel.call(new Prompt(new UserMessage(TEST_QUESTION)));
                String text = response == null || response.getResult() == null
                        || response.getResult().getOutput() == null
                        ? null : response.getResult().getOutput().getText();
                result.setSuccess(true);
                result.setMessage("连通成功，返回：" + abbreviate(text));
            }
        } catch (Exception e) {
            // 供应商的 401 / 404 / 超时原文比任何自定义文案都更有诊断价值，原样带出去
            result.setSuccess(false);
            result.setMessage(abbreviate(e.getMessage()));
            log.warn("模型连通性测试失败 id={} code={}", id, model.getModelCode(), e);
        }
        result.setCostMillis(System.currentTimeMillis() - start);
        return result;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /**
     * 实体转 VO，顺手把 Key 解密成打码值
     *
     * @param model 实体（含密文 Key）
     * @return 展示对象
     */
    private ModelVO toVo(AiModel model) {
        ModelVO vo = new ModelVO();
        vo.setId(model.getId());
        vo.setModelName(model.getModelName());
        vo.setModelCode(model.getModelCode());
        vo.setProvider(model.getProvider());
        vo.setModelType(model.getModelType());
        vo.setBaseUrl(model.getBaseUrl());
        vo.setDimension(model.getDimension());
        vo.setTemperature(model.getTemperature());
        vo.setTopP(model.getTopP());
        vo.setMaxTokens(model.getMaxTokens());
        vo.setIsDefault(model.getIsDefault());
        vo.setStatus(model.getStatus());
        vo.setRemark(model.getRemark());
        vo.setCreateTime(model.getCreateTime());

        boolean hasKey = StringUtils.hasText(model.getApiKey());
        vo.setHasKey(hasKey);
        if (hasKey) {
            try {
                vo.setApiKeyMask(AesGcmUtil.mask(decrypt(model.getApiKey())));
            } catch (Exception e) {
                // 换了 AES 密钥后旧密文解不开：不是列表页该炸的事，
                // 让用户看到"密钥异常"并去重填，比整页 500 有用
                vo.setApiKeyMask("密钥异常，请重填");
                log.warn("模型 id={} 的 Key 解密失败", model.getId(), e);
            }
        }
        return vo;
    }

    /**
     * 校验模型类型
     *
     * @param modelType 类型码
     */
    private void validateType(Integer modelType) {
        if (ModelTypeEnum.of(modelType) == null) {
            throw new BizException(400, "模型类型只能是 1 对话 / 2 向量 / 3 重排");
        }
    }

    /**
     * 加密 Key
     *
     * @param plain 明文 Key
     * @return Base64 密文
     */
    private String encrypt(String plain) {
        requireAesKey();
        try {
            return AesGcmUtil.encrypt(plain, aesKey);
        } catch (Exception e) {
            throw new BizException(500, "API Key 加密失败，请检查 rag.crypto.aes-key 配置");
        }
    }

    /**
     * 解密 Key
     *
     * @param cipher Base64 密文
     * @return 明文 Key
     */
    private String decrypt(String cipher) {
        requireAesKey();
        return AesGcmUtil.decrypt(cipher, aesKey);
    }

    /**
     * 确认 AES 密钥已配置
     *
     * <p>故意不在启动期校验：少了这个配置，只有"配 Key / 调模型"会失败，
     * 其他功能（会话、知识库）照常可用。为了一个加密配置让整个服务起不来，
     * 是把影响面放大。
     */
    private void requireAesKey() {
        if (!StringUtils.hasText(aesKey)) {
            throw new BizException(500,
                    "未配置 API Key 加密密钥，请在 Nacos 的 rag-ai 配置里添加 rag.crypto.aes-key");
        }
    }

    /**
     * 把指定模型设为同类型唯一默认
     *
     * @param id        模型主键
     * @param modelType 类型
     */
    private void switchDefault(Long id, Integer modelType) {
        modelMapper.clearDefault(modelType);
        modelMapper.markDefault(id);
    }

    /**
     * 请求里是否要求"设为默认"
     *
     * @param isDefault 0 否 1 是，可空
     * @return true 表示要求设为默认
     */
    private boolean isDefaultRequested(Integer isDefault) {
        return Integer.valueOf(IS_DEFAULT).equals(isDefault);
    }

    /**
     * 空白字符串转 null
     *
     * @param text 原值
     * @return 去掉首尾空格的值；全空白返回 null
     */
    private String trimToNull(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        return text.trim();
    }

    /**
     * 截断回显文本
     *
     * @param text 原始文本
     * @return 不超过 300 字的文本
     */
    private String abbreviate(String text) {
        if (!StringUtils.hasText(text)) {
            return "模型没有返回内容";
        }
        String oneLine = text.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= MAX_TEST_MESSAGE ? oneLine : oneLine.substring(0, MAX_TEST_MESSAGE) + "…";
    }
}
