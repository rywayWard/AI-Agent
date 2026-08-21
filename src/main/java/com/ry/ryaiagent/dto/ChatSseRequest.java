package com.ry.ryaiagent.dto;

import lombok.Data;

import java.util.List;

/**
 * SSE 聊天请求 DTO
 * 统一入口 /api/router/chat/sse 的 POST 请求体
 * 支持 message、sessionId、attachments 附件元数据
 */
@Data
public class ChatSseRequest {

    /**
     * 用户输入消息
     */
    private String message;

    /**
     * 会话 ID（用于多轮对话持久化）
     */
    private String sessionId;

    /**
     * 附件列表（前端上传完成后带回的元数据）
     */
    private List<FileAttachmentDTO> attachments;
}
