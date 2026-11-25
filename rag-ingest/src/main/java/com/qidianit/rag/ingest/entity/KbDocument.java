package com.qidianit.rag.ingest.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库文档
 *
 * <p>采集只负责"写进来"这一步：status 固定写 0（待处理）。
 * 解析/分块/向量化是索引管线（阶段 3）的事，它的入口就是这张表 status=0 的行。
 * 注意这张表**没有正文列**——正文落盘，file_path 指过去，与上传的文档完全同构。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("kb_document")
public class KbDocument {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long kbId;

    /** 文档标题：上传=文件名，采集=条目标题 */
    private String docName;

    /** html / json / txt / pdf / docx / md */
    private String docType;

    /** 正文落盘路径（采集侧必填），索引管线读它 */
    private String filePath;

    private Long fileSize;

    /** 内容 MD5，上传侧去重用；采集侧去重看 source_url */
    private String fileMd5;

    private Integer pageCount;

    /**
     * 处理状态，六态状态机：
     * 0待处理 1解析中 2清洗/分块中 3向量化中 4完成 5失败
     *
     * <p>推进必须用条件更新（{@code update ... set status=1 where id=? and status=0}），
     * 影响行数为 0 说明别的线程已经在处理，直接放弃。无条件 update 会让两个线程
     * 同时解析同一份文档，chunk 直接翻倍——这是异步管线最典型的坑。
     */
    private Integer status;

    private Integer chunkCount;

    private String errorMsg;

    /** 1本地上传 2采集入库 */
    private Integer sourceType;

    /** 采集来源 URL，引用溯源的依据，也是采集去重的键 */
    private String sourceUrl;

    private Integer deleted;
    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;
}
