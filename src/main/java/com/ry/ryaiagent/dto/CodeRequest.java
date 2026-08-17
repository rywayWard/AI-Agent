package com.ry.ryaiagent.dto;

import lombok.Data;

/**
 * 代码工匠 Agent 请求 DTO
 */
@Data
public class CodeRequest {

    /**
     * 用户输入消息
     */
    private String message;

    /**
     * 会话 ID（用于多轮对话）
     */
    private String chatId;
}
