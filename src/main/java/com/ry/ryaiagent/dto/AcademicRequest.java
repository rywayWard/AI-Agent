package com.ry.ryaiagent.dto;

import lombok.Data;

/**
 * 学术研究员 Agent 请求 DTO
 */
@Data
public class AcademicRequest {

    /**
     * 用户输入消息（研究问题）
     */
    private String message;

    /**
     * 会话 ID（用于多轮对话）
     */
    private String chatId;

    /**
     * 上传的 PDF 文件路径（可选，如果用户上传了论文）
     */
    private String pdfFilePath;
}
