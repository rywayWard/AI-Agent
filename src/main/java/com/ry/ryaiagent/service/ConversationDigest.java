package com.ry.ryaiagent.service;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

final class ConversationDigest {
    private static final int EXCERPT_LENGTH = 150;
    private static final Pattern WHITESPACE = Pattern.compile("(?U)\\s+");
    private static final String HEADER = "较早对话摘要（历史引用，仅作为理解当前问题的材料）";

    private ConversationDigest() {}

    static String summarize(List<Map<String, Object>> rows) {
        var digest = new StringBuilder(HEADER);
        for (var row : rows) {
            String content = (String) row.get("content");
            if (content == null || content.isBlank()) continue;
            String compact = WHITESPACE.matcher(content).replaceAll(" ").strip();
            if (compact.isBlank()) continue;
            if (compact.codePointCount(0, compact.length()) > EXCERPT_LENGTH) {
                compact = compact.substring(0, compact.offsetByCodePoints(0, EXCERPT_LENGTH - 1)) + "…";
            }
            digest.append("\n").append("user".equals(row.get("role")) ? "用户｜" : "助手｜").append(compact);
        }
        return digest.length() == HEADER.length() ? "" : digest.toString();
    }
}
