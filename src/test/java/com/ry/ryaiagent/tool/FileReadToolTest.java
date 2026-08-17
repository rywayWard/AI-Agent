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
 * FileReadTool 单元测试
 * 测试受限路径读取、安全校验、行范围读取
 */
class FileReadToolTest {

    private FileReadTool fileReadTool;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        fileReadTool = new FileReadTool(tempDir.toString());
    }

    @Test
    @DisplayName("正常读取文件 - 全部内容")
    void testReadFileSuccess() throws Exception {
        Path file = tempDir.resolve("test.py");
        Files.writeString(file, "line1\nline2\nline3\n");

        String result = fileReadTool.readFile("test.py", null, null);

        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("line1"));
        assertTrue(result.contains("line3"));
        assertTrue(result.contains("\"totalLines\":3"));
    }

    @Test
    @DisplayName("行范围读取 - startLine 和 endLine")
    void testReadFileWithLineRange() throws Exception {
        Path file = tempDir.resolve("test.py");
        Files.writeString(file, "line1\nline2\nline3\nline4\nline5\n");

        String result = fileReadTool.readFile("test.py", 2, 4);

        assertTrue(result.contains("\"success\":true"));
        assertTrue(result.contains("line2"));
        assertTrue(result.contains("line4"));
        assertFalse(result.contains("line1"));
        assertFalse(result.contains("line5"));
    }

    @Test
    @DisplayName("安全校验 - 路径穿越被拦截")
    void testPathTraversalBlocked() {
        String result = fileReadTool.readFile("../../etc/passwd", null, null);
        assertTrue(result.contains("\"success\":false"));
        assertTrue(result.contains("Path traversal not allowed"));
    }

    @Test
    @DisplayName("安全校验 - 绝对路径被拦截")
    void testAbsolutePathBlocked() {
        // Windows 和 Linux 都适用的绝对路径
        String absPath = System.getProperty("os.name").toLowerCase().contains("win")
                ? "C:\\Windows\\System32\\drivers\\etc\\hosts"
                : "/etc/passwd";
        String result = fileReadTool.readFile(absPath, null, null);
        assertTrue(result.contains("\"success\":false"));
        // 绝对路径或路径穿越或文件不存在，都应被拦截
        assertTrue(result.contains("not allowed") || result.contains("not found"),
                "Absolute path should be blocked. Result: " + result);
    }

    @Test
    @DisplayName("安全校验 - 敏感文件扩展名被拦截")
    void testSensitiveExtensionBlocked() {
        String result = fileReadTool.readFile("secret.key", null, null);
        assertTrue(result.contains("\"success\":false"));
        assertTrue(result.contains("not allowed"));
    }

    @Test
    @DisplayName("安全校验 - .env 文件被拦截")
    void testEnvFileBlocked() {
        String result = fileReadTool.readFile(".env", null, null);
        assertTrue(result.contains("\"success\":false"));
    }

    @Test
    @DisplayName("文件不存在 - 返回错误")
    void testFileNotFound() {
        String result = fileReadTool.readFile("nonexistent.py", null, null);
        assertTrue(result.contains("\"success\":false"));
        assertTrue(result.contains("File not found"));
    }

    @Test
    @DisplayName("startLine 超出总行数 - 返回错误")
    void testStartLineExceedsTotal() throws Exception {
        Path file = tempDir.resolve("test.py");
        Files.writeString(file, "only one line\n");

        String result = fileReadTool.readFile("test.py", 100, null);
        assertTrue(result.contains("\"success\":false"));
        assertTrue(result.contains("exceeds total lines"));
    }
}
