package com.qidianit.rag.ingest.enums;

/**
 * 文档处理状态（{@code kb_document.status} 六态状态机）
 *
 * <p><b>为什么要有这个枚举</b>：状态值至少出现在三处——管线推进（Java）、
 * 列表展示（前端字典）、进度轮询（接口返回值）。各处各写一份 {@code status == 3}
 * 的后果是：将来加一个状态，总有一处忘了改，而漏掉的那处不报错，只静默显示"未知"。
 * 把"码值 → 中文名 → 进度权重"收在一处，改一次全对。
 *
 * <p><b>progress 是阶段权重，不是真实百分比</b>：解析、分块、向量化都没有统一的
 * 进度回调（embedding 按 10 条一批调，每批耗时不同，按批数算的百分比会跳得很难看）。
 * 与其编一个精确到 1% 的假进度，不如老实按阶段给权重——用户真正要知道的是
 * "卡在哪一步、还要不要等"，不是一个会骗人的数字。
 *
 * <p>码值与 {@code kb_document.status} 的列注释严格一致，<b>不要改数值</b>：
 * 库里已有数据、前端字典、SQL 里的 {@code status in (0,1,2,3)} 全按它来。
 *
 * @author 戴着假发的程序员
 */
public enum DocStatusEnum {

    /** 刚上传 / 人工重试后回到这里，等着被线程池领走 */
    PENDING(0, "待处理", 0),

    /** 从 MinIO 拉文件 + 策略链解析（PDF 走 PDFBox，可能慢） */
    PARSING(1, "解析中", 15),

    /** 本地计算：清洗 + 递归分块，通常几百毫秒 */
    SPLITTING(2, "清洗/分块中", 45),

    /** 调 DashScope 算向量，最慢的一步（按 10 条一批） */
    VECTORIZING(3, "向量化中", 80),

    /** 终态：块已落库，chunk_count 已回填 */
    COMPLETED(4, "完成", 100),

    /** 终态：error_msg 里有原因，可人工重试 */
    FAILED(5, "失败", 100);

    /** 与 kb_document.status 对应的码值 */
    private final int code;

    /** 展示用中文名，前端直接拿来渲染，不再自建字典 */
    private final String label;

    /** 阶段进度权重 0~100 */
    private final int progress;

    DocStatusEnum(int code, String label, int progress) {
        this.code = code;
        this.label = label;
        this.progress = progress;
    }

    public int getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    public int getProgress() {
        return progress;
    }

    /**
     * 码值 → 枚举
     *
     * <p>查不到不抛异常：库里可能存了脏值（人工改库、未来新增状态未同步）。
     * 列表页因为一个脏值整页 500，比显示"未知"糟糕得多。
     *
     * @param code 状态码，允许 null
     * @return 永远不返回 null；未知一律按 {@link #PENDING} 处理（进度 0，最保守）
     */
    public static DocStatusEnum of(Integer code) {
        if (code == null) {
            return PENDING;
        }
        for (DocStatusEnum status : values()) {
            if (status.code == code) {
                return status;
            }
        }
        return PENDING;
    }

    /**
     * 是否正在处理（1/2/3）
     *
     * <p>前端据此决定是否继续轮询，后端据此判断能否重复提交入库任务。
     *
     * @return true 表示处理中，不应再次入队
     */
    public boolean isRunning() {
        return this == PARSING || this == SPLITTING || this == VECTORIZING;
    }

    /**
     * 是否终态（4/5）
     *
     * <p>终态文档不再被任何任务改动：失败回调不会把"已完成"改回"失败"。
     *
     * @return true 表示已完成或已失败
     */
    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED;
    }
}
