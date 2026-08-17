# Code Craftsman Agent - 后端类规划清单

## 包路径：com.ry.ryaiagent

---

## 一、Agent 类（继承 ToolCallAgent）

| 类名                   | 路径                              | 说明                                                |
| -------------------- | ------------------------------- | ------------------------------------------------- |
| `CodeCraftsmanAgent` | `agent/CodeCraftsmanAgent.java` | 代码工匠智能体，继承 `ToolCallAgent`，注入专属工具集和 System Prompt |

### 关键设计

```java
@Component
public class CodeCraftsmanAgent extends ToolCallAgent {
    public CodeCraftsmanAgent(
        ToolCallback[] codeCraftsmanTools,  // 专属工具集
        ChatModel dashscopeChatModel
    ) {
        super(codeCraftsmanTools);
        this.setName("codeCraftsman");
        this.setSystemPrompt(/* 从 prompts/code-craftsman.txt 加载 */);
        this.setNextStepPrompt(/* Next Step Prompt */);
        this.setMaxSteps(10);  // 代码任务可能需要更多步骤
        // 初始化 ChatClient
    }
}
```

---

## 二、工具类（4 个专属工具 + 1 个终止工具）

| 类名                        | 路径                                        | 说明                | 依赖                                  |
| ------------------------- | ----------------------------------------- | ----------------- | ----------------------------------- |
| `CodeExecutionTool`       | `tools/code/CodeExecutionTool.java`       | Docker 沙箱执行代码     | Docker Java Client / ProcessBuilder |
| `CodeReadFileTool`        | `tools/code/CodeReadFileTool.java`        | 读取项目工作目录文件        | Hutool FileUtil                     |
| `CodeWriteFileTool`       | `tools/code/CodeWriteFileTool.java`       | 写入项目工作目录文件        | Hutool FileUtil                     |
| `StackOverflowSearchTool` | `tools/code/StackOverflowSearchTool.java` | 搜索 Stack Overflow | SearchAPI / Stack Exchange API      |
| `TerminateTool`           | `tools/TerminateTool.java`                | 终止工具（复用现有）        | 无                                   |

### 工具注册

| 类名                              | 路径                                              | 说明                             |
| ------------------------------- | ----------------------------------------------- | ------------------------------ |
| `CodeCraftsmanToolRegistration` | `tools/code/CodeCraftsmanToolRegistration.java` | 代码工匠专属工具注册，返回 `ToolCallback[]` |

```java
@Configuration
public class CodeCraftsmanToolRegistration {
    @Value("${app.search.api-key:}")
    private String searchApiKey;

    @Value("${app.file.workspace-dir:./workspace}")
    private String workspaceDir;

    @Bean("codeCraftsmanTools")
    public ToolCallback[] codeCraftsmanTools() {
        return ToolCallbacks.from(
            new CodeExecutionTool(),
            new CodeReadFileTool(workspaceDir),
            new CodeWriteFileTool(workspaceDir),
            new StackOverflowSearchTool(searchApiKey),
            new TerminateTool()
        );
    }
}
```

---

## 三、Controller 层

| 类名                        | 路径                                        | 说明                 |
| ------------------------- | ----------------------------------------- | ------------------ |
| `CodeCraftsmanController` | `controller/CodeCraftsmanController.java` | 代码工匠 API 入口，SSE 流式 |

当前项目根目录：D:\WorkBuddy\ry-ai-agent 后端包路径：com.ry.aiagent 前端目录：ry-ai-agent-frontend（Vue3 + Element Plus） 技术栈：SpringBoot 3.x、Spring AI、PGVector、Ollama、MCP 任务阶段：第二阶段 2.2 代码工匠Agent 后端实现 新建/修改Java类清单： 1. agent/code/CodeCraftsmanAgent.java【新建】：ChatClient、绑定Prompt+工具、ReAct循环 2. agent/code/CodeCraftsmanConfig.java【新建】：模型、temperature配置 3. tool/CodeExecutionTool.java【新建】：@Tool注解，Docker沙箱隔离执行Python/Node 4. tool/FileReadTool.java【新建】：受限路径读取 5. tool/FileWriteTool.java【新建】：写入代码，增加用户确认校验 6. tool/WebSearchTool.java【复用改造】：StackOverflow联网检索 7. controller/AgentController.java【修改】：新增/api/agent/code SSE流式接口，返回Flux<String> 8. dto/CodeRequest.java、CodeResponse.java【新建】 核心逻辑：ReAct循环、PromptTemplate注入、SSE流式推送思考日志+代码片段 输出：每个Java文件完整代码，同步更新application.yml配置，最后提供Postman SSE测试方式



---

## 四、配置类

| 类名                    | 路径                                | 说明                                |
| --------------------- | --------------------------------- | --------------------------------- |
| `CodeCraftsmanConfig` | `config/CodeCraftsmanConfig.java` | 代码工匠配置（工作目录、Docker 设置、搜索 API Key） |

### application.yml 新增配置

```yaml
app:
  code-craftsman:
    workspace-dir: ${user.dir}/workspace/code-craftsman
    docker:
      enabled: true
      image: code-craftsman-sandbox:latest
      timeout: 30
      memory: 256m
  search:
    api-key: ${SEARCH_API_KEY:}
```

---

## 五、Prompt 加载

| 类名             | 路径                       | 说明                                    |
| -------------- | ------------------------ | ------------------------------------- |
| `PromptLoader` | `util/PromptLoader.java` | 从 classpath:prompts/ 加载 prompt 文本的工具类 |

```java
public class PromptLoader {
    public static String load(String resourcePath) {
        // 从 classpath:prompts/code-craftsman.txt 加载
        // 返回 String
    }
}
```

---

## 六、文件结构总览

```
src/main/java/com/ry/ryaiagent/
├── agent/
│   ├── BaseAgent.java                    (已有)
│   ├── ReActAgent.java                   (已有)
│   ├── ToolCallAgent.java                (已有)
│   ├── YuManus.java                      (已有)
│   └── CodeCraftsmanAgent.java           ★ 新增
├── tools/
│   ├── FileOperationTool.java            (已有，YuManus 通用)
│   ├── WebScrapingTool.java              (已有)
│   ├── TerminalOperationTool.java        (已有)
│   ├── ResourceDownloadTool.java         (已有)
│   ├── PDFGenerationTool.java            (已有)
│   ├── TerminateTool.java                (已有，复用)
│   ├── ToolRegistration.java             (已有，YuManus 通用)
│   └── code/                             ★ 新增目录
│       ├── CodeExecutionTool.java        ★ 新增
│       ├── CodeReadFileTool.java         ★ 新增
│       ├── CodeWriteFileTool.java        ★ 新增
│       ├── StackOverflowSearchTool.java  ★ 新增
│       └── CodeCraftsmanToolRegistration.java ★ 新增
├── controller/
│   ├── AiController.java                 (已有)
│   └── CodeCraftsmanController.java      ★ 新增
├── config/
│   ├── CorsConfig.java                   (已有)
│   └── CodeCraftsmanConfig.java          ★ 新增
└── util/
    └── PromptLoader.java                 ★ 新增

src/main/resources/
├── prompts/
│   └── code-craftsman.txt                ★ 新增（已完成）
└── application.yml                        (修改，新增配置项)
```

---

## 七、新增文件清单（共 7 个）

| # | 文件路径                                            | 类型 | 优先级 |
| - | ----------------------------------------------- | -- | --- |
| 1 | `agent/CodeCraftsmanAgent.java`                 | 新增 | P0  |
| 2 | `tools/code/CodeExecutionTool.java`             | 新增 | P0  |
| 3 | `tools/code/CodeReadFileTool.java`              | 新增 | P0  |
| 4 | `tools/code/CodeWriteFileTool.java`             | 新增 | P0  |
| 5 | `tools/code/StackOverflowSearchTool.java`       | 新增 | P1  |
| 6 | `tools/code/CodeCraftsmanToolRegistration.java` | 新增 | P0  |
| 7 | `controller/CodeCraftsmanController.java`       | 新增 | P0  |
| 8 | `config/CodeCraftsmanConfig.java`               | 新增 | P1  |
| 9 | `util/PromptLoader.java`                        | 新增 | P0  |

---

## 八、开发顺序建议

```
Step 1: PromptLoader → CodeCraftsmanAgent（骨架）
Step 2: CodeReadFileTool + CodeWriteFileTool（文件操作，无外部依赖）
Step 3: CodeCraftsmanToolRegistration + CodeCraftsmanController（注册 + API 入口）
Step 4: CodeExecutionTool（Docker 沙箱，需构建镜像）
Step 5: StackOverflowSearchTool（需 SearchAPI Key）
Step 6: CodeCraftsmanConfig + application.yml 配置
Step 7: 联调测试
```
