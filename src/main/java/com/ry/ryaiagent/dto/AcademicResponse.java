package com.ry.ryaiagent.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 学术研究员 Agent 响应 DTO
 * 用于 SSE 事件流中的结构化响应
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AcademicResponse {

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
    public static AcademicResponse thinking(String content, int step) {
        return AcademicResponse.builder()
                .type("thinking")
                .content(content)
                .step(step)
                .timestamp(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .build();
    }

    /**
     * 快速构建 answer 事件
     */
    public static AcademicResponse answer(String content, int step) {
        return AcademicResponse.builder()
                .type("answer")
                .content(content)
                .step(step)
                .timestamp(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .build();
    }

    /**
     * 快速构建 done 事件
     */
    public static AcademicResponse done(int step) {
        return AcademicResponse.builder()
                .type("done")
                .content("Research completed")
                .step(step)
                .timestamp(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .build();
    }

    /**
     * 快速构建 error 事件
     */
    public static AcademicResponse error(String content, int step) {
        return AcademicResponse.builder()
                .type("error")
                .content(content)
                .step(step)
                .timestamp(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .build();
    }
}
