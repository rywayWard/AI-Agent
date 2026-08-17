# 代码工匠 Agent — 压测验证方案

## 一、测试环境

| 项 | 配置 |
|----|------|
| 后端 | SpringBoot 3.4.4, Java 21, DashScope 通义千问 |
| 沙箱 | Docker（如不可用降级 ProcessBuilder） |
| 工作目录 | `${user.dir}/workspace/code-craftsman` |
| 前端 | Vue3 + EventSource |

## 二、单元测试执行

### 2.1 运行全部工具测试（不依赖 LLM）

```bash
cd D:\WorkBuddy\ry-ai-agent

# 运行工具测试（不需要 API Key）
mvn test -Dtest="com.ry.ryaiagent.tool.*" -pl .

# 或指定单个测试类
mvn test -Dtest=FileReadToolTest
mvn test -Dtest=FileWriteToolTest
mvn test -Dtest=CodeExecutionToolTest
mvn test -Dtest=WebSearchToolTest
```

### 2.2 运行 Agent 测试（不依赖 LLM）

```bash
mvn test -Dtest=CodeCraftsmanAgentTest
```

### 2.3 运行集成测试（需要 API Key + Spring 上下文）

```bash
# 确保 application-local.yml 中配置了 DashScope API Key
mvn test -Dtest=AgentControllerTest
```

### 2.4 运行全部测试

```bash
mvn test
```

## 三、SSE 接口手动验证

### 3.1 curl 验证

```bash
# 1. POST Flux<String>
curl -X POST http://localhost:8123/api/agent/code/chat \
  -H "Content-Type: application/json" \
  -H "Accept: text/event-stream" \
  -d '{"message":"用Python写一个冒泡排序","chatId":"test-001"}' \
  -N

# 2. GET ServerSentEvent
curl -N "http://localhost:8123/api/agent/code/chat/sse?message=hello"

# 3. GET SseEmitter
curl -N "http://localhost:8123/api/agent/code/chat/emitter?message=hello"
```

### 3.2 Postman 验证

```
Method: POST
URL: http://localhost:8123/api/agent/code/chat
Headers:
  Content-Type: application/json
  Accept: text/event-stream
Body (raw JSON):
  {"message": "用Python写一个快速排序算法并测试", "chatId": "pm-001"}
```

Postman 中 Body → raw → JSON，发送后底部选择 **"Stream"** 选项卡。

### 3.3 预期 SSE 事件流

```
data:{"type":"step","content":"Starting Code Craftsman Agent...","step":0,...}
data:{"type":"step","content":"Step 1/10","step":1,...}
data:{"type":"thinking","content":"分析需求，先用writeFile写入代码...","step":1,...}
data:{"type":"tool_call","content":"Tool: writeFile, Args: {...}","step":2,...}
data:{"type":"tool_result","content":"Tool writeFile result: {...}","step":2,...}
data:{"type":"tool_call","content":"Tool: executeCode, Args: {...}","step":3,...}
data:{"type":"tool_result","content":"Tool executeCode result: {stdout:...}","step":3,...}
data:{"type":"answer","content":"## 📋 任务摘要\n...","step":3,...}
data:{"type":"done","content":"Task completed","step":3,...}
```

## 四、SSE 中断测试

### 4.1 客户端主动中断

```bash
# 发送请求后 3 秒按 Ctrl+C 中断
curl -N "http://localhost:8123/api/agent/code/chat/sse?message=写一个复杂算法" &
sleep 3
kill %1
```

**验证点**：
- 后端日志应显示 SSE 连接中断
- Agent 线程应在连接关闭后清理资源（`cleanup()` 被调用）
- 不应有线程泄漏

### 4.2 超时中断

```bash
# 发送一个需要长时间处理的任务
curl -N --max-time 10 "http://localhost:8123/api/agent/code/chat/sse?message=写一个完整的Web服务器框架"
```

**验证点**：
- 10 秒后 curl 主动断开
- 后端 SseEmitter 超时（5 分钟）或连接中断触发 `onTimeout` / `onCompletion`

### 4.3 前端 EventSource 中断

```javascript
const es = new EventSource('/api/agent/code/chat/sse?message=test');
es.onmessage = (e) => console.log(e.data);
// 3 秒后中断
setTimeout(() => es.close(), 3000);
```

## 五、并发压测方案

### 5.1 并发 SSE 请求（Apache Bench）

```bash
# 10 个并发请求，每个请求间隔 1 秒
ab -n 10 -c 5 -t 30 -H "Accept: text/event-stream" \
  "http://localhost:8123/api/agent/code/chat/sse?message=hello"

# 关键指标：
# - Time per request（应 < 30s）
# - Failed requests（应为 0）
# - Complete requests（应 = 10）
```

### 5.2 多用户并发对话（Python 脚本）

```python
import requests
import threading
import time

URL = "http://localhost:8123/api/agent/code/chat"
HEADERS = {"Content-Type": "application/json", "Accept": "text/event-stream"}
MESSAGES = [
    "用Python写一个冒泡排序",
    "写一个Java单例模式",
    "用JavaScript写一个防抖函数",
    "用Python实现二分查找",
    "写一个SQL查询去重",
]

def send_request(msg, idx):
    try:
        resp = requests.post(URL, json={"message": msg, "chatId": f"perf-{idx}"},
                            headers=HEADERS, stream=True, timeout=60)
        events = 0
        for line in resp.iter_lines():
            if line:
                events += 1
        print(f"[{idx}] Done: {msg[:20]}... events={events}")
    except Exception as e:
        print(f"[{idx}] Error: {e}")

# 5 个并发线程
threads = []
for i, msg in enumerate(MESSAGES):
    t = threading.Thread(target=send_request, args=(msg, i))
    threads.append(t)
    t.start()

start = time.time()
for t in threads:
    t.join(timeout=120)
print(f"Total time: {time.time()-start:.1f}s")
```

### 5.3 压测验证清单

| # | 验证项 | 预期结果 | 验证方式 |
|---|--------|----------|----------|
| 1 | 单次请求响应时间 | < 30 秒 | curl 计时 |
| 2 | 5 并发请求全部成功 | 5/5 完成 | Python 脚本 |
| 3 | 10 并发请求全部成功 | 10/10 完成 | ab 命令 |
| 4 | SSE 事件流完整 | step→thinking→tool_call→tool_result→answer→done | 日志检查 |
| 5 | 线程无泄漏 | jstack 无残留 Agent 线程 | jstack PID |
| 6 | 内存无泄漏 | JVM 堆稳定 | jconsole 观察 |
| 7 | Docker 容器自动清理 | `docker ps -a` 无残留容器 | 命令检查 |
| 8 | 工作目录文件正确 | workspace/code-craftsman 下生成代码文件 | ls 检查 |
| 9 | 客户端中断后资源释放 | 后端日志显示 cleanup | 中断测试 |
| 10 | 安全策略生效 | 高危代码被拦截 | CodeExecutionToolTest |

## 六、回归测试

每次代码变更后执行：

```bash
# 1. 编译
mvn clean compile

# 2. 运行全部测试
mvn test

# 3. 运行安全相关测试
mvn test -Dtest="com.ry.ryaiagent.tool.CodeExecutionToolTest,com.ry.ryaiagent.tool.FileReadToolTest,com.ry.ryaiagent.tool.FileWriteToolTest"

# 4. 启动后端验证接口
mvn spring-boot:run
curl -N "http://localhost:8123/api/agent/code/chat/sse?message=hello"
```
