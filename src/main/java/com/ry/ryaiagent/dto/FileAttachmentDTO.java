package com.ry.ryaiagent.dto;

import lombok.Data;

/**
 * 文件附件 DTO
 * 用于前端上传完成后，将附件元数据随聊天请求一起发送给 SSE 接口
 */
@Data
public class FileAttachmentDTO {

    /**
     * 后端服务器完整本地磁盘路径（由 /api/workspace/upload 返回）
     */
    private String filePath;

    /**
     * 原始文件名
     */
    private String sourceName;
}
