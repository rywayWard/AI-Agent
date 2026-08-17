package com.ry.ryaiagent.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FileWriteTool 单元测试
 * 测试受限路径写入、覆盖校验、安全校验、大小限制
 */
class FileWriteToolTest {

    private FileWriteTool fileWriteTool;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        fileWriteTool = new FileWriteTool(tempDir.toString());
    }

    @Test
    @DisplayName("正常写入新文件")
    void testWriteNewFileSuccess() {
        String result = fileWriteTool.writeFile("hello.py", "print('hello world')", false);

        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("written successfully"));
        assertTrue(Files.exists(tempDir.resolve("hello.py")));
    }

    @Test
    @DisplayName("覆盖文件 - overwrite=true")
    void testOverwriteFile() throws Exception {
        // 先写入初始文件
        fileWriteTool.writeFile("test.py", "old content", false);
        // 覆盖
        String result = fileWriteTool.writeFile("test.py", "new content", true);

        assertTrue(result.contains("\"success\":true"));
        String content = Files.readString(tempDir.resolve("test.py"));
        assertEquals("new content", content);
    }

    @Test
    @DisplayName("覆盖校验 - overwrite=false 时拒绝覆盖")
    void testOverwriteBlockedWithoutFlag() {
        // 先写入初始文件
        fileWriteTool.writeFile("test.py", "old content", false);
        // 尝试不覆盖写入
        String result = fileWriteTool.writeFile("test.py", "new content", false);

        assertTrue(result.contains("\"success\":false"));
        assertTrue(result.contains("already exists"));
    }

    @Test
    @DisplayName("安全校验 - 路径穿越被拦截")
    void testPathTraversalBlocked() {
        String result = fileWriteTool.writeFile("../../malicious.py", "code", false);
        assertTrue(result.contains("\"success\":false"));
        assertTrue(result.contains("Path traversal not allowed"));
    }

    @Test
    @DisplayName("安全校验 - .sh 扩展名被拦截")
    void testShellScriptBlocked() {
        String result = fileWriteTool.writeFile("evil.sh", "#!/bin/bash\nrm -rf /", false);
        assertTrue(result.contains("\"success\":false"));
        assertTrue(result.contains("not allowed"));
    }

    @Test
    @DisplayName("安全校验 - .env 扩展名被拦截")
    void testEnvFileBlocked() {
        String result = fileWriteTool.writeFile("config.env", "SECRET=abc", false);
        assertTrue(result.contains("\"success\":false"));
    }

    @Test
    @DisplayName("大小限制 - 超过 1MB 被拒绝")
    void testFileSizeLimit() {
        // 构造 2MB 内容
        StringBuilder largeContent = new StringBuilder();
        for (int i = 0; i < 2 * 1024 * 1024; i++) {
            largeContent.append("a");
        }

        String result = fileWriteTool.writeFile("large.txt", largeContent.toString(), false);
        assertTrue(result.contains("\"success\":false"));
        assertTrue(result.contains("max file size"));
    }

    @Test
    @DisplayName("多级目录自动创建")
    void testAutoCreateDirectories() {
        String result = fileWriteTool.writeFile("src/main/java/Hello.java", "public class Hello {}", false);

        assertTrue(result.contains("\"success\":true"));
        assertTrue(Files.exists(tempDir.resolve("src/main/java/Hello.java")));
    }
}
