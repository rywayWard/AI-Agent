package com.ry.ryaiagent.agent;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;

/**
 * 工具执行结果摘要格式化器
 * 将工具返回的原始JSON数据转为用户可读的中文摘要
 * 各工具有独立的摘要生成逻辑，未知工具截取前80字符
 */
public class ToolResultFormatter {

    /**
     * 生成工具执行结果的中文摘要
     *
     * @param toolName    工具名称
     * @param rawData     原始返回数据（JSON字符串）
     * @return 用户可读的中文摘要
     */
    public static String formatSummary(String toolName, String rawData) {
        if (rawData == null || rawData.isEmpty()) {
            return "（无返回数据）";
        }

        // 尝试解析 JSON
        JSONObject parsed = null;
        String jsonData = rawData;

        // 尝试从 "Tool xxx result: {json}" 格式提取
        var match = rawData.matches("Tool\\s+\\w+\\s+result:\\s*\\{[\\s\\S]*\\}")
                ? rawData.replaceFirst("Tool\\s+\\w+\\s+result:\\s*", "")
                : rawData;

        try {
            parsed = JSONUtil.parseObj(match);
            jsonData = match;
        } catch (Exception e) {
            // JSON 解析失败，截取前80字符
            return rawData.length() > 80 ? rawData.substring(0, 80) + "..." : rawData;
        }

        // 根据工具类型生成摘要
        return switch (toolName) {
            case "searchKnowledgeBase" -> formatKnowledgeBaseResult(parsed);
            case "searchPapers" -> formatSearchPapersResult(parsed);
            case "generateReport" -> formatGenerateReportResult(parsed);
            case "readFile" -> formatReadFileResult(parsed);
            case "writeFile" -> formatWriteFileResult(parsed);
            case "executeCode" -> formatExecuteCodeResult(parsed);
            case "parsePDF" -> formatParsePDFResult(parsed);
            case "searchStackOverflow" -> formatStackOverflowResult(parsed);
            case "formatArxivReference" -> formatReferenceResult(rawData);
            case "parsePdfText" -> formatParsePdfTextResult(rawData);
            case "storePdfToVector" -> formatStorePdfToVectorResult(rawData);
            case "doTerminate" -> formatTerminateResult(parsed);
            default -> {
                // 未知工具：截取前80字符
                yield rawData.length() > 80 ? rawData.substring(0, 80) + "..." : rawData;
            }
        };
    }

    private static String formatKnowledgeBaseResult(JSONObject parsed) {
        int count = parsed.containsKey("results")
                ? parsed.getJSONArray("results").size()
                : parsed.getInt("count", 0);
        return count > 0
                ? "📖知识库检索｜召回 " + count + " 条片段"
                : "📖知识库检索｜未找到相关文献";
    }

    private static String formatSearchPapersResult(JSONObject parsed) {
        int count = parsed.containsKey("totalFound")
                ? parsed.getInt("totalFound", 0)
                : (parsed.containsKey("results") ? parsed.getJSONArray("results").size() : 0);
        return count > 0
                ? "📚检索论文｜命中 " + count + " 篇"
                : "📚检索论文｜未找到相关论文";
    }

    private static String formatGenerateReportResult(JSONObject parsed) {
        if (parsed.getBool("success", false)) {
            String filePath = parsed.getStr("filePath", "");
            String format = parsed.getStr("format", "");
            if (!filePath.isEmpty()) {
                return "📝报告生成成功｜" + format.toUpperCase() + "｜" + filePath;
            }
            return "📝报告生成成功";
        }
        return "❌报告生成失败｜" + parsed.getStr("message", "未知错误");
    }

    private static String formatReadFileResult(JSONObject parsed) {
        if (parsed.getBool("success", false)) {
            String filePath = parsed.getStr("filePath", "未知");
            int totalLines = parsed.getInt("totalLines", 0);
            return "📂文件读取成功｜" + filePath + "，共 " + totalLines + " 行";
        }
        return "❌文件读取失败｜" + parsed.getStr("message", "未知错误");
    }

    private static String formatWriteFileResult(JSONObject parsed) {
        if (parsed.getBool("success", false)) {
            String filePath = parsed.getStr("filePath", "未知");
            int linesWritten = parsed.getInt("linesWritten", 0);
            return "✅文件写入成功｜" + filePath + "，共 " + linesWritten + " 行";
        }
        return "❌文件写入失败｜" + parsed.getStr("message", "未知错误");
    }

    private static String formatExecuteCodeResult(JSONObject parsed) {
        int exitCode = parsed.getInt("exitCode", -1);
        long time = parsed.getLong("executionTime", 0L);
        String lang = parsed.getStr("language", "");
        if (exitCode == 0) {
            return "⚡代码执行成功｜" + (lang.isEmpty() ? "" : lang + "｜") + "耗时 " + time + "ms";
        }
        return "⚡代码执行失败｜退出码 " + exitCode;
    }

    private static String formatParsePDFResult(JSONObject parsed) {
        if (parsed.getBool("success", false)) {
            int pageCount = parsed.getInt("pageCount", 0);
            String title = parsed.getStr("title", "");
            if (!title.isEmpty()) {
                return "📄PDF 解析成功｜" + title + "｜" + pageCount + " 页";
            }
            return "📄PDF 解析成功｜" + pageCount + " 页";
        }
        return "❌PDF 解析失败｜" + parsed.getStr("message", "未知错误");
    }

    private static String formatStackOverflowResult(JSONObject parsed) {
        int count = parsed.containsKey("results")
                ? parsed.getJSONArray("results").size()
                : parsed.getInt("count", 0);
        return count > 0
                ? "🔍Stack Overflow｜找到 " + count + " 条结果"
                : "🔍Stack Overflow｜未找到相关结果";
    }

    private static String formatReferenceResult(String rawData) {
        if (rawData.startsWith("Error:")) {
            return "❌参考文献格式化失败｜" + rawData.substring(6).trim();
        }
        return "📖参考文献格式化成功｜GB/T 7714";
    }

    private static String formatParsePdfTextResult(String rawData) {
        if (rawData.startsWith("Error:")) {
            return "❌PDF文本提取失败｜" + rawData.substring(6).trim();
        }
        // 提取关键信息：Pages 和 Characters
        int pages = 0;
        int chars = 0;
        var pageMatch = java.util.regex.Pattern.compile("Pages:\\s*(\\d+)").matcher(rawData);
        if (pageMatch.find()) pages = Integer.parseInt(pageMatch.group(1));
        var charMatch = java.util.regex.Pattern.compile("Characters:\\s*(\\d+)").matcher(rawData);
        if (charMatch.find()) chars = Integer.parseInt(charMatch.group(1));
        return "📄PDF文本提取成功｜" + pages + " 页｜" + chars + " 字符";
    }

    private static String formatStorePdfToVectorResult(String rawData) {
        if (rawData.startsWith("Error:")) {
            return "❌文档向量入库失败｜" + rawData.substring(6).trim();
        }
        // 提取 Chunks 数量
        int chunks = 0;
        var chunkMatch = java.util.regex.Pattern.compile("Chunks:\\s*(\\d+)").matcher(rawData);
        if (chunkMatch.find()) chunks = Integer.parseInt(chunkMatch.group(1));
        return "✅文档已切片存入向量库｜" + chunks + " 个分片｜可进行知识库检索";
    }

    /**
     * SSE 工具调用参数路径脱敏
     * 将 filePath 字段的完整磁盘路径替换为纯文件名，防止服务器目录结构泄露到前端
     * 仅修改展示层 JSON，不影响实际传给工具的参数
     *
     * 识别规则：
     * - Windows: 以盘符开头，如 D:/ C:\
     * - Linux/Unix: 以 / 开头的绝对路径
     *
     * @param argsJson 工具调用参数 JSON 字符串
     * @return 脱敏后的 JSON 字符串（filePath 值替换为纯文件名）
     */
    public static String sanitizeToolCallArgs(String argsJson) {
        if (argsJson == null || argsJson.isEmpty()) {
            return argsJson;
        }
        try {
            JSONObject parsed = JSONUtil.parseObj(argsJson);
            boolean modified = false;
            for (String key : parsed.keySet()) {
                if ("filePath".equals(key)) {
                    String value = parsed.getStr(key);
                    if (value != null && isDiskPath(value)) {
                        // 提取纯文件名：取最后一个 / 或 \ 之后的部分
                        String fileName = extractFileName(value);
                        parsed.set(key, fileName);
                        modified = true;
                    }
                }
            }
            return modified ? parsed.toString() : argsJson;
        } catch (Exception e) {
            // JSON 解析失败，返回原文（不做脱敏，保证不破坏原数据）
            return argsJson;
        }
    }

    /**
     * 判断是否为磁盘绝对路径
     * Windows: 匹配 X:/ 或 X:\ 格式
     * Linux/Unix: 以 / 开头
     */
    private static boolean isDiskPath(String path) {
        if (path == null || path.isEmpty()) return false;
        // Windows 盘符路径：D:/  C:\ 等
        if (path.length() >= 3 && Character.isLetter(path.charAt(0)) && path.charAt(1) == ':'
                && (path.charAt(2) == '/' || path.charAt(2) == '\\')) {
            return true;
        }
        // Unix 绝对路径
        return path.startsWith("/");
    }

    /**
     * 从完整路径中提取纯文件名
     */
    private static String extractFileName(String path) {
        if (path == null || path.isEmpty()) return path;
        // 统一处理 / 和 \ 分隔符
        int lastSep = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return lastSep >= 0 ? path.substring(lastSep + 1) : path;
    }

    private static String formatTerminateResult(JSONObject parsed) {
        return parsed.getStr("message", "✅任务结束");
    }
}
