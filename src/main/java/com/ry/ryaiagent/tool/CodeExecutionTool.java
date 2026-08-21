package com.ry.ryaiagent.tool;

import cn.hutool.json.JSONUtil;
import com.ry.ryaiagent.config.WorkspaceConfig;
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
 * 代码沙箱执行工具（多用户隔离版）
 * 临时文件写入 {base-path}/{userId}/code-craftsman/.sandbox/ 目录
 * 安全加固 + 多用户隔离校验
 */
@Slf4j
public class CodeExecutionTool {

    /** Agent 类型 */
    private static final String AGENT_TYPE = "code-craftsman";

    /** 最大输出长度 64KB */
    private static final int MAX_OUTPUT_LENGTH = 64 * 1024;

    private final boolean dockerEnabled;
    private final String dockerImage;
    private final int timeoutSeconds;
    private final String userId;
    private final WorkspaceConfig workspaceConfig;

    /** 语言 -> 文件扩展名 */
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

    /**
     * 兼容旧版构造
     */
    public CodeExecutionTool(boolean dockerEnabled, String dockerImage, int timeoutSeconds, String workspaceDir) {
        this.dockerEnabled = dockerEnabled;
        this.dockerImage = dockerImage;
        this.timeoutSeconds = timeoutSeconds;
        this.workspaceConfig = null;
        this.userId = WorkspaceConfig.DEFAULT_USER_ID;
    }

    /**
     * 多用户隔离版构造
     */
    public CodeExecutionTool(boolean dockerEnabled, String dockerImage, int timeoutSeconds,
                             String userId, WorkspaceConfig workspaceConfig) {
        this.dockerEnabled = dockerEnabled;
        this.dockerImage = dockerImage;
        this.timeoutSeconds = timeoutSeconds;
        this.workspaceConfig = workspaceConfig;
        this.userId = (userId != null && !userId.isBlank()) ? userId : WorkspaceConfig.DEFAULT_USER_ID;
    }

    private String getWorkspaceDir() {
        if (workspaceConfig != null) {
            return workspaceConfig.getUserWorkspacePath(userId, AGENT_TYPE);
        }
        return Path.of(System.getProperty("user.dir"), "workspace", AGENT_TYPE).toAbsolutePath().normalize().toString();
    }

    @Tool(description = "Execute code in a sandboxed environment. " +
            "Supports python, javascript, typescript, java, sql, go, rust, cpp. " +
            "Security: Docker isolation with --cap-drop=ALL --read-only --network=none, " +
            "code static analysis blocks dangerous patterns, 30s timeout, 256MB memory limit. " +
            "Docker MUST be available — ProcessBuilder fallback is disabled for security.")
    public String executeCode(
            @ToolParam(description = "Programming language: python, javascript, typescript, java, sql, go, rust, cpp") String language,
            @ToolParam(description = "Complete source code to execute") String code,
            @ToolParam(description = "Standard input for the program (optional)", required = false) String stdin
    ) {
        log.info("Executing {} code for userId={}, length: {} chars", language, userId, code != null ? code.length() : 0);

        // 0. 安全校验（代码静态分析）
        String securityError = SandboxSecurityPolicy.validate(language, code);
        if (securityError != null) {
            log.warn("Code blocked by security policy: {}", securityError);
            return buildResult("", "Security policy violation: " + securityError, -1, 0, false);
        }

        // 1. Docker 必须可用（生产环境禁止 ProcessBuilder 回退）
        if (!dockerEnabled) {
            log.error("Docker is disabled (app.code-craftsman.docker.enabled=false). Code execution refused for security.");
            return buildResult("", "Code execution is disabled: Docker sandbox is not enabled. " +
                    "Set app.code-craftsman.docker.enabled=true and ensure Docker is running.", -1, 0, false);
        }
        if (!isDockerAvailable()) {
            log.error("Docker is enabled but not available. Code execution refused for security.");
            return buildResult("", "Code execution is unavailable: Docker is not running. " +
                    "Start Docker service and try again.", -1, 0, false);
        }

        // 2. 写入临时文件到用户隔离目录
        String ext = LANGUAGE_EXTENSIONS.getOrDefault(language.toLowerCase(), ".txt");
        String fileName = "sandbox_" + System.currentTimeMillis() + ext;
        Path tempFile;

        try {
            String workspaceDir = getWorkspaceDir();
            Path sandboxDir = Path.of(workspaceDir, ".sandbox");
            Files.createDirectories(sandboxDir);
            tempFile = sandboxDir.resolve(fileName);

            // 多用户安全校验
            if (workspaceConfig != null) {
                String accessError = workspaceConfig.validatePathBelongsToUser(tempFile.toString(), userId, AGENT_TYPE);
                if (accessError != null) {
                    return buildResult("", accessError, -1, 0, false);
                }
            }

            Files.writeString(tempFile, code, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return buildResult("", "Failed to write temp file: " + e.getMessage(), -1, 0, false);
        }

        // 3. 仅通过 Docker 执行
        return executeWithDocker(tempFile, language, stdin);
    }

    private String executeWithDocker(Path tempFile, String language, String stdin) {
        String containerPath = "/workspace/" + tempFile.getFileName();
        String command = buildDockerCommand(language, containerPath);

        List<String> cmd = new ArrayList<>();
        cmd.add("docker");
        cmd.add("run");
        cmd.add("--rm");
        for (String arg : SandboxSecurityPolicy.getDockerSecurityArgs()) {
            cmd.add(arg);
        }
        cmd.add("-v");
        cmd.add(tempFile.getParent().toAbsolutePath() + ":/workspace:ro");
        cmd.add(dockerImage);
        cmd.add("sh");
        cmd.add("-c");
        cmd.add(command);

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);

        return executeProcess(pb, stdin);
    }

    private String executeWithProcessBuilder(Path tempFile, String language, String stdin) {
        try {
            String[] command = buildLocalCommand(language, tempFile.toAbsolutePath().toString());
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            applyUtf8Environment(pb, language);
            return executeProcess(pb, stdin);
        } catch (Exception e) {
            return buildResult("", "Failed to build local command: " + e.getMessage(), -1, 0, false);
        }
    }

    private void applyUtf8Environment(ProcessBuilder pb, String language) {
        String lang = language == null ? "" : language.toLowerCase();
        if ("python".equals(lang)) {
            pb.environment().put("PYTHONUTF8", "1");
            pb.environment().put("PYTHONIOENCODING", "utf-8");
            pb.environment().put("LC_ALL", "C.UTF-8");
        } else if ("javascript".equals(lang) || "typescript".equals(lang)) {
            pb.environment().put("NODE_OPTIONS", "--no-warnings");
            pb.environment().put("FORCE_COLOR", "0");
            pb.environment().put("NODE_NO_WARNINGS", "1");
        }
        pb.environment().put("PYTHONUNBUFFERED", "1");
    }

    private String executeProcess(ProcessBuilder pb, String stdin) {
        long startTime = System.currentTimeMillis();
        StringBuilder output = new StringBuilder();

        try {
            Process process = pb.start();

            if (stdin != null && !stdin.isEmpty()) {
                process.getOutputStream().write(stdin.getBytes(StandardCharsets.UTF_8));
                process.getOutputStream().flush();
                process.getOutputStream().close();
            }

            Thread readerThread = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        synchronized (output) {
                            output.append(line).append("\n");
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

            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            long executionTime = System.currentTimeMillis() - startTime;

            if (!finished) {
                process.destroyForcibly();
                readerThread.join(2000);
                process.waitFor(2, TimeUnit.SECONDS);
                return buildResult(output.toString(), "Execution timed out after " + timeoutSeconds + "s", -1, executionTime, true);
            }

            readerThread.join(3000);

            int exitCode = process.exitValue();
            return buildResult(output.toString(), exitCode != 0 ? "Exit code: " + exitCode : "", exitCode, executionTime, false);

        } catch (Exception e) {
            long executionTime = System.currentTimeMillis() - startTime;
            return buildResult(output.toString(), "Execution error: " + e.getMessage(), -1, executionTime, false);
        }
    }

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

    private String[] buildLocalCommand(String language, String filePath) {
        return switch (language.toLowerCase()) {
            case "python" -> new String[]{"python", filePath};
            case "javascript" -> new String[]{"node", filePath};
            case "java" -> new String[]{"javac", filePath};
            case "sql" -> new String[]{"sqlite3", ":memory:", ".read " + filePath};
            default -> new String[]{"cat", filePath};
        };
    }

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
