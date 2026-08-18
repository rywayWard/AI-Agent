package com.ry.ryaiagent.tool.security;

import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 沙箱安全策略
 * 对用户提交的代码进行静态检查，拦截高危操作
 */
@Slf4j
public class SandboxSecurityPolicy {

    /** 代码最大长度 100KB */
    public static final int MAX_CODE_LENGTH = 100 * 1024;

    /** 高危关键字黑名单（按语言分类） */
    private static final List<Pattern> DANGEROUS_PATTERNS = List.of(
            // 文件系统破坏
            Pattern.compile("(?i)\\brm\\s+-rf\\b"),
            Pattern.compile("(?i)\\bdel\\s+/[sqf]\\b"),
            Pattern.compile("(?i)\\brmdir\\s+/s\\b"),
            Pattern.compile("(?i)\\bformat\\b"),
            // 网络操作（Docker --network=none 已隔离，本地降级时需要拦截）
            Pattern.compile("(?i)\\bsocket\\s*\\.\\s*socket\\b"),
            Pattern.compile("(?i)\\brequests\\.\\b"),
            Pattern.compile("(?i)\\bhttp\\.\\b"),
            Pattern.compile("(?i)\\bfetch\\s*\\("),
            Pattern.compile("(?i)\\baxios\\b"),
            // 系统命令执行
            Pattern.compile("(?i)\\bos\\.system\\b"),
            Pattern.compile("(?i)\\bsubprocess\\b"),
            Pattern.compile("(?i)\\bexec\\s*\\("),
            Pattern.compile("(?i)\\bRuntime\\.getRuntime\\b"),
            Pattern.compile("(?i)\\bProcessBuilder\\b"),
            Pattern.compile("(?i)\\bchild_process\\b"),
            // 环境变量读取
            Pattern.compile("(?i)\\bos\\.environ\\b"),
            Pattern.compile("(?i)\\bSystem\\.getenv\\b"),
            // 反射/动态加载
            Pattern.compile("(?i)\\b__import__\\b"),
            Pattern.compile("(?i)\\beval\\s*\\("),
            Pattern.compile("(?i)\\bexec\\s*\\("),
            // Fork 炸弹
            Pattern.compile("(?i):\\(\\)\\s*\\{\\s*\\|\\s*:&\\s*\\};:"),
            Pattern.compile("(?i)\\bfork\\s*\\b.*\\bwhile"),
            // 无限循环检测（简单模式）
            Pattern.compile("(?i)\\bwhile\\s*\\(\\s*true\\s*\\)"),
            Pattern.compile("(?i)\\bwhile\\s+True\\b"),
            // 磁盘耗尽
            Pattern.compile("(?i)\\bos\\.\\s*write\\b.*\\*"),
            Pattern.compile("(?i)/dev/(?:null|zero|urandom|sd)")
    );

    /** 禁止导入的模块（Python）— os 模块已放行，危险操作 os.system/os.remove 由 DANGEROUS_PATTERNS 拦截 */
    private static final List<String> BLOCKED_PYTHON_IMPORTS = List.of(
            "subprocess", "shutil", "ctypes", "multiprocessing",
            "signal", "socket", "http", "urllib", "requests", "asyncio.subprocess"
    );

    /** 禁止导入的模块（Node.js） */
    private static final List<String> BLOCKED_NODE_IMPORTS = List.of(
            "child_process", "fs", "net", "http", "https", "dgram", "cluster", "worker_threads"
    );

    /**
     * 安全校验代码内容
     *
     * @param language 编程语言
     * @param code     代码内容
     * @return null 表示通过，非 null 为拒绝原因
     */
    public static String validate(String language, String code) {
        // 1. 长度校验
        if (code == null || code.isEmpty()) {
            return "Code cannot be empty";
        }
        if (code.length() > MAX_CODE_LENGTH) {
            return "Code exceeds max length (" + MAX_CODE_LENGTH + " bytes), got " + code.length();
        }

        // 2. 高危关键字检测
        for (Pattern pattern : DANGEROUS_PATTERNS) {
            if (pattern.matcher(code).find()) {
                String reason = "Dangerous pattern detected: " + pattern.pattern();
                log.warn("Sandbox security block: {}", reason);
                return reason;
            }
        }

        // 3. 语言特定校验
        String langCheck = checkLanguageSpecific(language.toLowerCase(), code);
        if (langCheck != null) {
            return langCheck;
        }

        return null; // 通过
    }

    /**
     * 语言特定安全校验
     */
    private static String checkLanguageSpecific(String language, String code) {
        return switch (language) {
            case "python" -> checkPythonImports(code);
            case "javascript", "typescript" -> checkNodeImports(code);
            default -> null;
        };
    }

    /**
     * Python 导入校验
     */
    private static String checkPythonImports(String code) {
        for (String mod : BLOCKED_PYTHON_IMPORTS) {
            // 匹配 import os / import os.path / from os import xxx
            Pattern importPattern = Pattern.compile("(?i)^(?:import\\s+" + mod + "\\b|from\\s+" + mod + "\\b)", Pattern.MULTILINE);
            if (importPattern.matcher(code).find()) {
                return "Blocked Python import: " + mod;
            }
        }
        return null;
    }

    /**
     * Node.js require 校验
     */
    private static String checkNodeImports(String code) {
        for (String mod : BLOCKED_NODE_IMPORTS) {
            // 匹配 require('fs') / require("fs") / import ... from 'fs'
            Pattern requirePattern = Pattern.compile("(?i)require\\s*\\(\\s*['\"]" + mod + "['\"]\\s*\\)");
            Pattern importPattern = Pattern.compile("(?i)import\\s+.*from\\s*['\"]" + mod + "['\"]");
            if (requirePattern.matcher(code).find() || importPattern.matcher(code).find()) {
                return "Blocked Node.js import: " + mod;
            }
        }
        return null;
    }

    /**
     * 获取 Docker 安全运行参数
     * 用于 CodeExecutionTool 构建 docker run 命令
     */
    public static String[] getDockerSecurityArgs() {
        return new String[]{
                "--network=none",           // 网络隔离
                "--memory=256m",            // 内存限制 256MB
                "--memory-swap=256m",       // 禁止 swap
                "--cpus=1",                 // CPU 限制 1 核
                "--cpu-shares=512",         // CPU 权重（降低优先级）
                "--cap-drop=ALL",           // 移除所有 Linux capabilities
                "--security-opt=no-new-privileges",  // 禁止提权
                "--pids-limit=64",          // 进程数限制（防 fork 炸弹）
                "--read-only",              // 只读根文件系统
                "--tmpfs=/tmp:rw,size=16m",  // tmpfs 临时目录（16MB）
                "--ulimit=nofile=64:64",    // 文件描述符限制
                "--ulimit=nproc=64:64",     // 进程数限制
                "--ulimit=fsize=1048576:1048576", // 文件大小限制 1MB
                "--ulimit=cpu=30",          // CPU 时间限制 30 秒
                "--oom-kill-disable=false",  // 允许 OOM killer
                "--init"                     // 使用 init 进程（正确回收僵尸进程）
        };
    }
}
