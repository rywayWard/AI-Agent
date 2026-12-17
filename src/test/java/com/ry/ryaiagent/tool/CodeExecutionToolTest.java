package com.ry.ryaiagent.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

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
    void refusesExecutionWithoutDocker() throws Exception {
        var result = MAPPER.readTree(codeExecutionTool.executeCode("python", "print(123)", null));
        assertEquals(-1, result.path("exitCode").asInt());
        assertEquals("", result.path("stdout").asText());
        assertTrue(result.path("stderr").asText().contains("Docker sandbox is not enabled"));
        assertFalse(result.path("timedOut").asBoolean());
        assertFalse(java.nio.file.Files.exists(tempDir.resolve(".sandbox")));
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
    @DisplayName("允许的 Python 代码仍须经过 Docker 沙箱")
    void testAllowedImportStillRequiresSandbox() {
        String code = "import os\nprint(os.getcwd())";
        String result = codeExecutionTool.executeCode("python", code, null);

        assertTrue(result.contains("Docker sandbox is not enabled"));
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
