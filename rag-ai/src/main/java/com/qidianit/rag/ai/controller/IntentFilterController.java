package com.qidianit.rag.ai.controller;

import com.qidianit.rag.ai.dto.IntentResult;
import com.qidianit.rag.ai.support.IntentClassifier;
import com.qidianit.rag.common.result.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 意图分流验证接口（只读，不上线主流程）
 *
 * <p>IntentClassifier 写完先单独测，不接 ChatServiceImpl——分类逻辑里规则、JSON 解析、
 * 兜底三层都得能独立验证，混进主流程就只能"发一句话看答案"了。
 * 上线前可删，或留着作为管理端调试工具。
 *
 * <p>历史固定传空列表，等于单轮场景；想测多轮指代判定，
 * 把该会话最近两条消息查出来传进 classify 即可。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/intent")
public class IntentFilterController {

    private final IntentClassifier intentClassifier;

    public IntentFilterController(IntentClassifier intentClassifier) {
        this.intentClassifier = intentClassifier;
    }

    /**
     * 试分类一句话
     *
     * @param message 待分类文本
     * @return 意图结果（intent / needClarify / clarifyQuestion / clarifyOptions）
     */
    @GetMapping
    public R<IntentResult> intentTest(String message) {
        return R.ok(intentClassifier.classify(message, List.of(), "debug-intent-test"));
    }
}
