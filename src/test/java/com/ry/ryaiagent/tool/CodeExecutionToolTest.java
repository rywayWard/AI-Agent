package com.ry.ryaiagent.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ry.ryaiagent.tool.security.SandboxSecurityPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * CodeExecutionTool 单元测试
 * 测试代码执行、安全策略拦截、超时处理
 * 注意：Docker 相关测试需要本地安装 Docker，会自动降级
 */
class CodeExecutionToolTest {

    private CodeExecutionTool codeExecutionTool;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        // dockerEnabled=false 强制使用 ProcessBuilder，便于 CI 环境测试
        codeExecutionTool = new CodeExecutionTool(false, "code-craftsman-sandbox:latest", 10, tempDir.toString());
    }

    @Test
    @DisplayName("执行 Python Hello World")
    void testExecutePythonHelloWorld() throws Exception {
        String code = "print('Hello, World!')";
        String result = codeExecutionTool.executeCode("python", code, null);

        assertTrue(result.contains("\"stdout\""));
        assertTrue(result.contains("Hello, World!"));
        assertTrue(result.contains("\"exitCode\":0"));
    }

    @Test
    @DisplayName("执行 Python 数学计算")
    void testExecutePythonMath() throws Exception {
        String code = "print(2 + 3)\nprint(10 * 10)";
        String result = codeExecutionTool.executeCode("python", code, null);

        assertTrue(result.contains("5"));
        assertTrue(result.contains("100"));
        assertTrue(result.contains("\"exitCode\":0"));
    }

    @Test
    @DisplayName("执行 JavaScript 代码")
    void testExecuteJavaScript() throws Exception {
        String code = "console.log('Hello from JS'); console.log(42);";
        String result = codeExecutionTool.executeCode("javascript", code, null);

        assertTrue(result.contains("Hello from JS"));
        assertTrue(result.contains("42"));
    }

    @Test
    @DisplayName("Python stdin 输入")
    void testExecuteWithStdin() throws Exception {
        String code = "name = input()\nprint(f'Hello, {name}!')";
        String result = codeExecutionTool.executeCode("python", code, "CodeCraftsman");

        assertTrue(result.contains("Hello, CodeCraftsman!"));
    }

    // ===== 安全策略测试 =====

    @Test
    @DisplayName("安全策略 - 拦截 rm -rf 命令")
    void testBlockRmRf() {
        String code = "import os\nos.system('rm -rf /')";
        String result = codeExecutionTool.executeCode("python", code, null);

        assertTrue(result.contains("Security policy violation"));
    }

    @Test
    @DisplayName("安全策略 - 拦截 Python os 模块导入")
    void testBlockOsImport() {
        String code = "import os\nprint(os.getcwd())";
        String result = codeExecutionTool.executeCode("python", code, null);

        assertTrue(result.contains("Security policy violation"));
        assertTrue(result.contains("Blocked Python import: os"));
    }

    @Test
    @DisplayName("安全策略 - 拦截 subprocess 导入")
    void testBlockSubprocessImport() {
        String code = "import subprocess\nsubprocess.run(['ls'])";
        String result = codeExecutionTool.executeCode("python", code, null);

        assertTrue(result.contains("Security policy violation"));
    }

    @Test
    @DisplayName("安全策略 - 拦截 eval() 调用")
    void testBlockEval() {
        String code = "x = eval('__import__(\"os\")')";
        String result = codeExecutionTool.executeCode("python", code, null);

        assertTrue(result.contains("Security policy violation"));
    }

    @Test
    @DisplayName("安全策略 - 拦截 Node.js child_process")
    void testBlockChildProcess() {
        String code = "const cp = require('child_process');\ncp.exec('ls', (e, o) => console.log(o));";
        String result = codeExecutionTool.executeCode("javascript", code, null);

        assertTrue(result.contains("Security policy violation"));
    }

    @Test
    @DisplayName("安全策略 - 拦截 while(true) 无限循环")
    void testBlockInfiniteLoop() {
        String code = "while True:\n    print('loop')";
        String result = codeExecutionTool.executeCode("python", code, null);

        assertTrue(result.contains("Security policy violation"));
    }

    @Test
    @DisplayName("安全策略 - 拦截空代码")
    void testBlockEmptyCode() {
        String result = codeExecutionTool.executeCode("python", "", null);
        assertTrue(result.contains("Security policy violation"));
        assertTrue(result.contains("cannot be empty"));
    }

    @Test
    @DisplayName("安全策略 - 超长代码被拦截")
    void testBlockOversizedCode() {
        StringBuilder code = new StringBuilder("x = 1\n");
        for (int i = 0; i < 200 * 1024; i++) {
            code.append("#");
        }

        String result = codeExecutionTool.executeCode("python", code.toString(), null);
        assertTrue(result.contains("Security policy violation"));
        assertTrue(result.contains("max length"));
    }

    @Test
    @DisplayName("超时处理 - 长时间执行被终止")
    void testTimeoutHandling() {
        // 2 秒超时（构造一个持续输出但总时长超过 2 秒的循环）
        CodeExecutionTool shortTimeoutTool = new CodeExecutionTool(false, "test", 2, tempDir.toString());
        // 持续输出确保 readLine() 不会阻塞，让 waitFor 超时能触发
        String code = "for i in range(100):\n    print(i)\n    import time\n    time.sleep(0.5)";

        String result = shortTimeoutTool.executeCode("python", code, null);
        // 验证超时机制（timedOut=true 或 exitCode=-1）
        assertTrue(result.contains("\"exitCode\":-1") || result.contains("\"timedOut\":true"),
                "Should timeout. Result: " + result);
    }

    @Test
    @DisplayName("执行结果包含 JSON 字段")
    void testResultJsonFields() throws Exception {
        String result = codeExecutionTool.executeCode("python", "print(1)", null);
        var json = MAPPER.readValue(result, java.util.Map.class);

        assertTrue(json.containsKey("stdout"));
        assertTrue(json.containsKey("stderr"));
        assertTrue(json.containsKey("exitCode"));
        assertTrue(json.containsKey("executionTime"));
        assertTrue(json.containsKey("timedOut"));
    }
}
