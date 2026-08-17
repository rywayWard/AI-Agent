package com.ry.ryaiagent.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 代码工匠 Agent 响应 DTO
 * 用于 SSE 事件流中的结构化响应
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CodeResponse {

    /**
     * 事件类型：thinking / tool_call / tool_result / answer / step / done / error
     */
    private String type;

    /**
     * 事件内容
     */
    private String content;

    /**
     * 当前步骤
     */
    private Integer step;

    /**
     * 时间戳
     */
    private String timestamp;

    /**
     * 工具名称（仅 tool_call / tool_result 事件有值）
     */
    private String tool;

    /**
     * 快速构建 thinking 事件
     */
    public static CodeResponse thinking(String content, int step) {
        return CodeResponse.builder()
                .type("thinking")
                .content(content)
                .step(step)
                .timestamp(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .build();
    }

    /**
     * 快速构建 answer 事件
     */
    public static CodeResponse answer(String content, int step) {
        return CodeResponse.builder()
                .type("answer")
                .content(content)
                .step(step)
                .timestamp(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .build();
    }

    /**
     * 快速构建 done 事件
     */
    public static CodeResponse done(int step) {
        return CodeResponse.builder()
                .type("done")
                .content("Task completed")
                .step(step)
                .timestamp(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .build();
    }

    /**
     * 快速构建 error 事件
     */
    public static CodeResponse error(String content, int step) {
        return CodeResponse.builder()
                .type("error")
                .content(content)
                .step(step)
                .timestamp(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .build();
    }
}
