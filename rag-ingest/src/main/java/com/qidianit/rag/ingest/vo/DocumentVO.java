package com.qidianit.rag.ingest.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 文档列表项 / 详情
 *
 * <p>字段与 {@code kb_document} 基本一一对应，<b>唯一被刻意去掉的是 {@code file_path}</b>：
 * 那是服务器上的对象 key（如 {@code kb/1/2026-11-09/xxx.pdf}），
 * 返回给浏览器既没有用处，又把存储结构白送出去——路径本身就是攻击面的一部分。
 *
 * <p>比表多出来的是 {@code kbName}：详情页和文档页的面包屑要显示"属于哪个库"，
 * 让前端再发一次知识库详情请求纯属浪费，一次 join 就带出来了。
 *
 * <p>{@code status} 是六态状态机，不在 VO 里转成中文——转换属于展示层职责，
 * 后端返回数字，前端按同一套字典渲染，两边都改的时候不会出现"后端改了文案前端没跟上"。
 *
 * @author 戴着假发的程序员
 */
@Data
public class DocumentVO {

    private Long id;

    /** 所属知识库主键 */
    private Long kbId;

    /** 所属知识库名称，来自 left join kb_knowledge；库被删除时可能为 null */
    private String kbName;

    /** 文档名称，含扩展名，如 医疗指南.pdf */
    private String docName;

    /** 文件类型：pdf / docx / md / txt / html */
    private String docType;

    /** 文件大小（字节），前端负责格式化成 KB / MB */
    private Long fileSize;

    /** 内容 MD5，上传去重用；采集入库的文档可能为空 */
    private String fileMd5;

    /** PDF 页数，非 PDF 或未解析时为空 */
    private Integer pageCount;

    /** 0待处理 1解析中 2清洗/分块中 3向量化中 4完成 5失败 */
    private Integer status;

    /** 已生成的分块数 */
    private Integer chunkCount;

    /** 失败原因，仅 status=5 时有值 */
    private String errorMsg;

    /** 来源：1本地上传 2采集入库 */
    private Integer sourceType;

    /** 采集来源 URL，仅 sourceType=2 时有值，引用溯源要用 */
    private String sourceUrl;

    /** 上传/采集发起人 */
    private Long createBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    /**
     * 是否秒传命中
     *
     * <p>true 表示这次上传的文件此前已经存在，服务端没有写 MinIO、没有插库，
     * 直接把老文档返回；false 表示真的存了一份新的。
     * 放在 VO 而不是入库实体里，因为它是"本次请求的结果"，不是文档的固有属性。
     * 列表和详情接口不查这一列，所以永远返回 null，前端只在 upload 的响应里判断。
     */
    private Boolean dedup;
}
