# 代码工匠 Agent — 安全策略清单

## 一、沙箱安全架构

```
用户代码 → SandboxSecurityPolicy.validate（静态检查）
                ↓ 通过
         CodeExecutionTool
                ↓
    ┌──── Docker 可用？────┐
    │ 是                   │ 否
    ↓                      ↓
Docker 沙箱执行          ProcessBuilder 本地执行
（全量安全参数）          （安全策略已前置拦截）
```

## 二、安全策略清单

### 2.1 代码静态检查（SandboxSecurityPolicy）

| # | 检查项 | 拦截规则 | 说明 |
|---|--------|----------|------|
| 1 | 代码长度 | > 100KB 拒绝 | 防止资源耗尽 |
| 2 | 空代码 | 空字符串拒绝 | 基础校验 |
| 3 | 文件破坏命令 | `rm -rf` / `del /s` / `format` | 防止文件系统破坏 |
| 4 | 网络操作 | `socket` / `requests` / `http` / `fetch` / `axios` | 防止网络攻击（Docker 已隔离，降级时拦截） |
| 5 | 系统命令执行 | `os.system` / `subprocess` / `exec()` / `ProcessBuilder` / `Runtime.getRuntime` / `child_process` | 防止命令注入 |
| 6 | 环境变量读取 | `os.environ` / `System.getenv` | 防止敏感信息泄露 |
| 7 | 反射/动态加载 | `__import__` / `eval()` / `exec()` | 防止代码注入 |
| 8 | Fork 炸弹 | `:(){:\|:&};:` / `fork while` | 防止进程耗尽 |
| 9 | 无限循环 | `while(true)` / `while True` | 防止 CPU 耗尽 |
| 10 | 磁盘耗尽 | `/dev/null` / `/dev/zero` | 防止磁盘填充 |
| 11 | Python 禁止导入 | `os` `subprocess` `shutil` `ctypes` `multiprocessing` `signal` `socket` `http` `urllib` `requests` | 模块级拦截 |
| 12 | Node.js 禁止导入 | `child_process` `fs` `net` `http` `https` `dgram` `cluster` `worker_threads` | 模块级拦截 |

### 2.2 Docker 沙箱安全参数

| # | Docker 参数 | 作用 |
|---|-------------|------|
| 1 | `--network=none` | 完全网络隔离 |
| 2 | `--memory=256m` | 内存限制 256MB |
| 3 | `--memory-swap=256m` | 禁止使用 swap |
| 4 | `--cpus=1` | CPU 限制 1 核 |
| 5 | `--cpu-shares=512` | 降低 CPU 优先级 |
| 6 | `--cap-drop=ALL` | 移除所有 Linux capabilities |
| 7 | `--security-opt=no-new-privileges` | 禁止权限提升 |
| 8 | `--pids-limit=64` | 进程数限制（防 fork 炸弹） |
| 9 | `--read-only` | 只读根文件系统 |
| 10 | `--tmpfs=/tmp:rw,size=16m` | tmpfs 临时目录 16MB |
| 11 | `--ulimit=nofile=64:64` | 文件描述符限制 |
| 12 | `--ulimit=nproc=64:64` | 用户进程数限制 |
| 13 | `--ulimit=fsize=1048576:1048576` | 写入文件大小限制 1MB |
| 14 | `--ulimit=cpu=30` | CPU 时间限制 30 秒 |
| 15 | `--oom-kill-disable=false` | 允许 OOM killer 杀进程 |
| 16 | `--init` | 使用 init 进程（回收僵尸进程） |
| 17 | `--rm` | 执行完毕自动删除容器 |
| 18 | 代码文件只读挂载 `:ro` | 防止代码篡改宿主机文件 |

### 2.3 文件路径安全（FileReadTool / FileWriteTool）

| # | 检查项 | 说明 |
|---|--------|------|
| 1 | 路径穿越拦截 | `..` / `~` 被拒绝 |
| 2 | 绝对路径拦截 | 只允许相对路径 |
| 3 | 路径规范化校验 | `Path.normalize()` 后检查是否在 workspace 内 |
| 4 | 敏感扩展名拦截 | `.env` `.key` `.pem` `.p12` `.sh` `.bat` `.exe` 等 |
| 5 | 敏感文件名拦截 | `.env` `id_rsa` `credentials.json` `.npmrc` 等 |
| 6 | 写入大小限制 | 单文件最大 1MB |
| 7 | 覆盖确认 | 默认 `overwrite=false`，需显式确认 |

### 2.4 进程级安全

| # | 措施 | 说明 |
|---|------|------|
| 1 | 超时强制终止 | 30 秒超时 `destroyForcibly()` |
| 2 | 进程回收 | 超时后 `waitFor(2s)` 确保进程退出 |
| 3 | 输出截断 | 最大 64KB 输出，防止内存耗尽 |
| 4 | stderr 合并 | `redirectErrorStream(true)` 防止 stderr 阻塞 |

## 三、安全测试覆盖

| 测试类 | 测试数 | 覆盖项 |
|--------|--------|--------|
| `FileReadToolTest` | 8 | 正常读取、行范围、路径穿越、绝对路径、敏感文件、文件不存在、行号越界 |
| `FileWriteToolTest` | 8 | 正常写入、覆盖、覆盖拦截、路径穿越、.sh 拦截、.env 拦截、大小限制、多级目录 |
| `CodeExecutionToolTest` | 15 | Python/JS 执行、stdin、安全策略拦截（rm -rf/os/subprocess/eval/child_process/while True/空代码/超长/超时）、JSON 格式 |
| `CodeCraftsmanAgentTest` | 7 | Prompt 加载、Agent 实例化、Flux 空消息、JSON 格式、常量、Prompt 不存在 |
| `AgentControllerTest` | 7 | POST/GET SSE 接口可达、Content-Type、空消息、缺失字段、JSON 事件格式 |
| **合计** | **45** | |
