package com.ry.ryaiagent.tool;

import cn.hutool.json.JSONUtil;
import com.ry.ryaiagent.tool.security.SandboxSecurityPolicy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 代码沙箱执行工具（安全加固版）
 * 主方案：Docker 容器隔离执行（全量安全参数）
 * 降级方案：ProcessBuilder 本地执行（启用安全策略拦截）
 *
 * 安全加固：
 * 1. 代码静态检查（SandboxSecurityPolicy.validate）拦截高危关键字
 * 2. Docker 全量安全参数（--cap-drop=ALL / --read-only / --pids-limit / --ulimit）
 * 3. 超时强制终止 + 进程资源回收
 * 4. 输出截断（防止内存耗尽）
 */
@Slf4j
public class CodeExecutionTool {

    /** 最大输出长度 64KB（防止内存耗尽） */
    private static final int MAX_OUTPUT_LENGTH = 64 * 1024;

    private final boolean dockerEnabled;
    private final String dockerImage;
    private final int timeoutSeconds;
    private final String workspaceDir;

    /** 语言 → 文件扩展名 */
    private static final Map<String, String> LANGUAGE_EXTENSIONS = new HashMap<>();

    static {
        LANGUAGE_EXTENSIONS.put("python", ".py");
        LANGUAGE_EXTENSIONS.put("javascript", ".js");
        LANGUAGE_EXTENSIONS.put("typescript", ".ts");
        LANGUAGE_EXTENSIONS.put("java", ".java");
        LANGUAGE_EXTENSIONS.put("sql", ".sql");
        LANGUAGE_EXTENSIONS.put("go", ".go");
        LANGUAGE_EXTENSIONS.put("rust", ".rs");
        LANGUAGE_EXTENSIONS.put("cpp", ".cpp");
    }

    public CodeExecutionTool(boolean dockerEnabled, String dockerImage, int timeoutSeconds, String workspaceDir) {
        this.dockerEnabled = dockerEnabled;
        this.dockerImage = dockerImage;
        this.timeoutSeconds = timeoutSeconds;
        this.workspaceDir = workspaceDir;
    }

    @Tool(description = "Execute code in a sandboxed environment. " +
            "Supports python, javascript, typescript, java, sql, go, rust, cpp. " +
            "Security: Docker isolation with --cap-drop=ALL --read-only --network=none, " +
            "code static analysis blocks dangerous patterns, 30s timeout, 256MB memory limit. " +
            "Falls back to ProcessBuilder with security policy if Docker is unavailable.")
    public String executeCode(
            @ToolParam(description = "Programming language: python, javascript, typescript, java, sql, go, rust, cpp") String language,
            @ToolParam(description = "Complete source code to execute") String code,
            @ToolParam(description = "Standard input for the program (optional)", required = false) String stdin
    ) {
        log.info("Executing {} code, length: {} chars", language, code != null ? code.length() : 0);

        // 0. 安全校验（代码静态分析）
        String securityError = SandboxSecurityPolicy.validate(language, code);
        if (securityError != null) {
            log.warn("Code blocked by security policy: {}", securityError);
            return buildResult("", "Security policy violation: " + securityError, -1, 0, false);
        }

        // 1. 写入临时文件
        String ext = LANGUAGE_EXTENSIONS.getOrDefault(language.toLowerCase(), ".txt");
        String fileName = "sandbox_" + System.currentTimeMillis() + ext;
        Path tempFile;

        try {
            Path sandboxDir = Path.of(workspaceDir, ".sandbox");
            Files.createDirectories(sandboxDir);
            tempFile = sandboxDir.resolve(fileName);
            Files.writeString(tempFile, code, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return buildResult("", "Failed to write temp file: " + e.getMessage(), -1, 0, false);
        }

        // 2. 选择执行方式
        if (dockerEnabled && isDockerAvailable()) {
            return executeWithDocker(tempFile, language, stdin);
        } else {
            log.warn("Docker unavailable, using ProcessBuilder fallback (security policy active)");
            return executeWithProcessBuilder(tempFile, language, stdin);
        }
    }

    /**
     * Docker 沙箱执行（全量安全参数）
     */
    private String executeWithDocker(Path tempFile, String language, String stdin) {
        String containerPath = "/workspace/" + tempFile.getFileName();
        String command = buildDockerCommand(language, containerPath);

        // 构建 docker run 命令（含全量安全参数）
        List<String> cmd = new ArrayList<>();
        cmd.add("docker");
        cmd.add("run");
        cmd.add("--rm");
        // 全量安全参数（来自 SandboxSecurityPolicy）
        for (String arg : SandboxSecurityPolicy.getDockerSecurityArgs()) {
            cmd.add(arg);
        }
        // 挂载代码文件（只读）
        cmd.add("-v");
        cmd.add(tempFile.getParent().toAbsolutePath() + ":/workspace:ro");
        // 镜像和执行命令
        cmd.add(dockerImage);
        cmd.add("sh");
        cmd.add("-c");
        cmd.add(command);

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);

        return executeProcess(pb, stdin);
    }

    /**
     * ProcessBuilder 本地执行（降级方案，安全策略已在前置校验中生效）
     */
    private String executeWithProcessBuilder(Path tempFile, String language, String stdin) {
        try {
            String[] command = buildLocalCommand(language, tempFile.toAbsolutePath().toString());
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            // Windows 默认 Python 用 cp936(GBK) 读源码 + 写 stdout，导致中文 / Unicode 乱码
            // 强制 UTF-8 模式：源码按 UTF-8 解析，stdout/stderr 按 UTF-8 输出
            applyUtf8Environment(pb, language);
            return executeProcess(pb, stdin);
        } catch (Exception e) {
            return buildResult("", "Failed to build local command: " + e.getMessage(), -1, 0, false);
        }
    }

    /**
     * 给 Python / Node 子进程强制 UTF-8 环境，避免 Windows cp936 编码乱码
     */
    private void applyUtf8Environment(ProcessBuilder pb, String language) {
        String lang = language == null ? "" : language.toLowerCase();
        if ("python".equals(lang)) {
            // PYTHONUTF8=1 (Python 3.7+) 强制 UTF-8 模式：源码按 UTF-8 解析、I/O 按 UTF-8 编码
            pb.environment().put("PYTHONUTF8", "1");
            pb.environment().put("PYTHONIOENCODING", "utf-8");
            // 兜底环境变量，部分 Windows Python 发行版识别 LC_ALL
            pb.environment().put("LC_ALL", "C.UTF-8");
        } else if ("javascript".equals(lang) || "typescript".equals(lang)) {
            // Node.js 在 Windows 上默认按系统代码页输出，强制 UTF-8
            pb.environment().put("NODE_OPTIONS", "--no-warnings");
            pb.environment().put("FORCE_COLOR", "0");
            // Node 18+ 支持此环境变量；旧版本忽略
            pb.environment().put("NODE_NO_WARNINGS", "1");
        }
        // 通用兜底：设置 JVM 端的 stdout 编码（影响 ProcessBuilder 输出读取）
        pb.environment().put("PYTHONUNBUFFERED", "1");
    }

    /**
     * 执行进程并收集输出
     * 使用独立线程读取输出，确保超时能正确触发
     */
    private String executeProcess(ProcessBuilder pb, String stdin) {
        long startTime = System.currentTimeMillis();
        StringBuilder output = new StringBuilder();

        try {
            Process process = pb.start();

            // 写入 stdin
            if (stdin != null && !stdin.isEmpty()) {
                process.getOutputStream().write(stdin.getBytes(StandardCharsets.UTF_8));
                process.getOutputStream().flush();
                process.getOutputStream().close();
            }

            // 使用独立线程读取输出，避免 readLine() 阻塞导致超时失效
            Thread readerThread = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        synchronized (output) {
                            output.append(line).append("\n");
                            // 输出截断保护
                            if (output.length() > MAX_OUTPUT_LENGTH) {
                                output.append("\n[Output truncated at ").append(MAX_OUTPUT_LENGTH).append(" bytes]");
                                break;
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("Output reader thread error: {}", e.getMessage());
                }
            });
            readerThread.setDaemon(true);
            readerThread.start();

            // 等待进程完成（带超时）— 此时主线程不会被 readLine 阻塞
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            long executionTime = System.currentTimeMillis() - startTime;

            if (!finished) {
                process.destroyForcibly();
                // 等待 reader 线程结束
                readerThread.join(2000);
                // 确保进程被回收
                process.waitFor(2, TimeUnit.SECONDS);
                return buildResult(output.toString(), "Execution timed out after " + timeoutSeconds + "s", -1, executionTime, true);
            }

            // 等待 reader 线程完成读取
            readerThread.join(3000);

            int exitCode = process.exitValue();
            return buildResult(output.toString(), exitCode != 0 ? "Exit code: " + exitCode : "", exitCode, executionTime, false);

        } catch (Exception e) {
            long executionTime = System.currentTimeMillis() - startTime;
            return buildResult(output.toString(), "Execution error: " + e.getMessage(), -1, executionTime, false);
        }
    }

    /**
     * 构建 Docker 内执行命令
     */
    private String buildDockerCommand(String language, String containerPath) {
        return switch (language.toLowerCase()) {
            case "python" -> "python3 " + containerPath;
            case "javascript" -> "node " + containerPath;
            case "typescript" -> "npx ts-node " + containerPath;
            case "java" -> "javac " + containerPath + " && java -cp /workspace Main";
            case "sql" -> "sqlite3 :memory: < " + containerPath;
            case "go" -> "go run " + containerPath;
            case "rust" -> "rustc " + containerPath + " -o /tmp/out && /tmp/out";
            case "cpp" -> "g++ " + containerPath + " -o /tmp/out && /tmp/out";
            default -> "cat " + containerPath;
        };
    }

    /**
     * 构建本地执行命令
     */
    private String[] buildLocalCommand(String language, String filePath) {
        return switch (language.toLowerCase()) {
            case "python" -> new String[]{"python", filePath};
            case "javascript" -> new String[]{"node", filePath};
            case "java" -> new String[]{"javac", filePath};
            case "sql" -> new String[]{"sqlite3", ":memory:", ".read " + filePath};
            default -> new String[]{"cat", filePath};
        };
    }

    /**
     * 检测 Docker 是否可用
     */
    private boolean isDockerAvailable() {
        try {
            Process process = new ProcessBuilder("docker", "info").start();
            boolean finished = process.waitFor(5, TimeUnit.SECONDS);
            return finished && process.exitValue() == 0;
        } catch (Exception e) {
            log.warn("Docker not available, falling back to ProcessBuilder: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 构建执行结果 JSON
     */
    private String buildResult(String stdout, String stderr, int exitCode, long executionTime, boolean timedOut) {
        Map<String, Object> result = new HashMap<>();
        result.put("stdout", stdout);
        result.put("stderr", stderr);
        result.put("exitCode", exitCode);
        result.put("executionTime", executionTime);
        result.put("timedOut", timedOut);
        try {
            return JSONUtil.toJsonStr(result);
        } catch (Exception e) {
            return "{\"stdout\":\"" + stdout + "\",\"stderr\":\"" + stderr + "\",\"exitCode\":" + exitCode + "}";
        }
    }
}
