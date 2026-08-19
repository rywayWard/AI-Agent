package com.ry.ryaiagent.agent;

import cn.hutool.core.util.StrUtil;
import com.ry.ryaiagent.agent.model.AgentState;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 抽象基础代理类，管理代理状态和执行流程。
 * 提供 Flux.create + FluxSink 模式的流式输出，SSE 统一推送 JSON 事件。
 * 事件 type 固定集合：thinking / tool_call / tool_result / step / answer / done / error
 */
@Data
@Slf4j
public abstract class BaseAgent {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // ── 事件类型常量 ──
    public static final String EVENT_THINKING = "thinking";
    public static final String EVENT_TOOL_CALL = "tool_call";
    public static final String EVENT_TOOL_RESULT = "tool_result";
    public static final String EVENT_STEP = "step";
    public static final String EVENT_ANSWER = "answer";
    public static final String EVENT_DONE = "done";
    public static final String EVENT_ERROR = "error";

    // 核心属性
    private String name;

    // 提示词
    private String systemPrompt;
    private String nextStepPrompt;

    // 代理状态
    private AgentState state = AgentState.IDLE;

    // 执行步骤控制
    private int currentStep = 0;
    private int maxSteps = 10;

    // SSE 连接断开后的取消标志（前端点击停止按钮时设置为 true）
    private volatile boolean cancelled = false;

    // LLM 大模型
    private ChatClient chatClient;

    // Memory 记忆（需要自主维护会话上下文）
    private List<Message> messageList = new ArrayList<>();

    // ────────────────────── 流式输出（Flux.create + FluxSink） ──────────────────────

    /**
     * 流式执行 Agent，返回 Flux<String>（SSE 事件流）
     * 强制使用 Flux.create(sink -> { ... }) 模式，所有 think/act 逻辑在 sink 回调内部执行。
     * 子类必须实现此方法。
     *
     * @param userPrompt 用户输入
     * @return Flux<String> SSE 事件流，每个元素是 JSON 字符串
     */
    public abstract Flux<String> runFlux(String userPrompt);

    // ────────────────────── JSON 事件构建工具方法 ──────────────────────

    /**
     * 构建 SSE 事件 JSON 字符串（无 toolName）
     *
     * @param type    事件类型（thinking/tool_call/tool_result/step/answer/done/error）
     * @param content 事件内容
     * @param step    当前步骤
     * @return JSON 字符串
     */
    protected String jsonEvent(String type, String content, int step) {
        return jsonEvent(type, content, step, null);
    }

    /**
     * 构建 SSE 事件 JSON 字符串（带 toolName，用于 tool_call / tool_result）
     *
     * @param type     事件类型
     * @param content  事件内容
     * @param step     当前步骤
     * @param toolName 工具名称（可选）
     * @return JSON 字符串
     */
    protected String jsonEvent(String type, String content, int step, String toolName) {
        return jsonEvent(type, content, step, toolName, null);
    }

    /**
     * 构建 SSE 事件 JSON 字符串（带 toolName + detail，用于 tool_result）
     * content = 用户可读摘要，detail = 原始完整JSON数据（折叠展开查看）
     *
     * @param type     事件类型
     * @param content  用户可读摘要
     * @param step     当前步骤
     * @param toolName 工具名称
     * @param detail   原始完整数据（可选，仅 tool_result 使用）
     * @return JSON 字符串
     */
    protected String jsonEvent(String type, String content, int step, String toolName, String detail) {
        String timestamp = LocalDateTime.now().format(FORMATTER);
        StringBuilder sb = new StringBuilder(64 + (content != null ? content.length() : 0));
        sb.append("{\"type\":\"").append(type).append("\",\"content\":\"").append(escapeJson(content))
                .append("\",\"step\":").append(step).append(",\"timestamp\":\"").append(timestamp).append("\"");
        if (toolName != null && !toolName.isEmpty()) {
            sb.append(",\"toolName\":\"").append(escapeJson(toolName)).append("\"");
        }
        if (detail != null && !detail.isEmpty()) {
            sb.append(",\"detail\":\"").append(escapeJson(detail)).append("\"");
        }
        sb.append("}");
        return sb.toString();
    }

    /**
     * 向 FluxSink 推送事件
     *
     * @param sink    FluxSink
     * @param type    事件类型
     * @param content 事件内容
     */
    protected void emitSinkEvent(FluxSink<String> sink, String type, String content) {
        sink.next(jsonEvent(type, content, currentStep));
    }

    /**
     * 向 FluxSink 推送事件（带 step）
     *
     * @param sink    FluxSink
     * @param type    事件类型
     * @param content 事件内容
     * @param step    当前步骤
     */
    protected void emitSinkEvent(FluxSink<String> sink, String type, String content, int step) {
        sink.next(jsonEvent(type, content, step));
    }

    /**
     * 向 FluxSink 推送事件（带 toolName）
     *
     * @param sink     FluxSink
     * @param type     事件类型
     * @param content  事件内容
     * @param step     当前步骤
     * @param toolName 工具名称
     */
    protected void emitSinkEvent(FluxSink<String> sink, String type, String content, int step, String toolName) {
        sink.next(jsonEvent(type, content, step, toolName));
    }

    /**
     * 向 FluxSink 推送事件（带 toolName + detail，用于 tool_result）
     *
     * @param sink     FluxSink
     * @param type     事件类型
     * @param content  用户可读摘要
     * @param step     当前步骤
     * @param toolName 工具名称
     * @param detail   原始完整数据
     */
    protected void emitSinkEvent(FluxSink<String> sink, String type, String content, int step, String toolName, String detail) {
        sink.next(jsonEvent(type, content, step, toolName, detail));
    }

    // ────────────────────── JSON 转义 ──────────────────────

    /**
     * 手动 JSON 字符串转义：仅处理必要的特殊字符，中文原样保留
     */
    protected String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);  // 中文字符和其他 Unicode 直接输出
                    }
                }
            }
        }
        return sb.toString();
    }

    // ────────────────────── 同步执行（保留兼容） ──────────────────────

    /**
     * 运行代理（同步方式）
     */
    public String run(String userPrompt) {
        if (this.state != AgentState.IDLE) {
            throw new RuntimeException("Cannot run agent from state: " + this.state);
        }
        if (StrUtil.isBlank(userPrompt)) {
            throw new RuntimeException("Cannot run agent with empty user prompt");
        }
        this.state = AgentState.RUNNING;
        messageList.add(new UserMessage(userPrompt));
        List<String> results = new ArrayList<>();
        try {
            for (int i = 0; i < maxSteps && state != AgentState.FINISHED; i++) {
                int stepNumber = i + 1;
                currentStep = stepNumber;
                log.info("Executing step {}/{}", stepNumber, maxSteps);
                String stepResult = step();
                String result = "Step " + stepNumber + ": " + stepResult;
                results.add(result);
            }
            if (currentStep >= maxSteps) {
                state = AgentState.FINISHED;
                results.add("Terminated: Reached max steps (" + maxSteps + ")");
            }
            return String.join("\n", results);
        } catch (Exception e) {
            state = AgentState.ERROR;
            log.error("error executing agent", e);
            return "执行错误" + e.getMessage();
        } finally {
            this.cleanup();
        }
    }

    /**
     * 定义单个步骤（子类实现）
     */
    public abstract String step();

    /**
     * 清理资源
     */
    protected void cleanup() {
        // 子类可以重写此方法来清理资源
    }
}
