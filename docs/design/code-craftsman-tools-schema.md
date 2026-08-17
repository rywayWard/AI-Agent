# Code Craftsman Agent - 工具入出参 Schema

## 工具总览

| 工具名                   | 用途       | 入参                             | 出参                                      |
| --------------------- | -------- | ------------------------------ | --------------------------------------- |
| `executeCode`         | 沙箱执行代码   | language, code, stdin?         | stdout, stderr, exitCode, executionTime |
| `readFile`            | 读取文件内容   | filePath, startLine?, endLine? | content, totalLines, filePath           |
| `writeFile`           | 写入文件内容   | filePath, content, overwrite?  | success, filePath, linesWritten         |
| `searchStackOverflow` | 联网搜索技术问题 | query, language?, limit?       | results[{title, url, answer, score}]    |



---

## 1. executeCode — 容器沙箱执行

### 功能描述

在隔离的 Docker 容器中执行代码，支持 Java、Python、JavaScript、TypeScript 等语言。  
容器超时 30 秒自动终止，内存限制 256MB。

### 入参 Schema

```json
{
  "type": "object",
  "properties": {
    "language": {
      "type": "string",
      "description": "编程语言，支持: java, python, javascript, typescript, sql, go, rust, cpp",
      "enum": ["java", "python", "javascript", "typescript", "sql", "go", "rust", "cpp"]
    },
    "code": {
      "type": "string",
      "description": "要执行的完整代码"
    },
    "stdin": {
      "type": "string",
      "description": "标准输入内容（可选），用于需要用户输入的程序"
    }
  },
  "required": ["language", "code"]
}
```

### 出参 Schema

```json
{
  "type": "object",
  "properties": {
    "stdout": {
      "type": "string",
      "description": "标准输出内容"
    },
    "stderr": {
      "type": "string",
      "description": "标准错误输出内容"
    },
    "exitCode": {
      "type": "integer",
      "description": "退出码，0 表示成功，非 0 表示失败"
    },
    "executionTime": {
      "type": "integer",
      "description": "执行耗时（毫秒）"
    },
    "timedOut": {
      "type": "boolean",
      "description": "是否超时"
    }
  }
}
```

### Java @Tool 注解定义

```java
@Tool(description = "Execute code in a sandboxed Docker container. "
    + "Supports java, python, javascript, typescript, sql, go, rust, cpp. "
    + "Timeout: 30s. Memory limit: 256MB.")
public String executeCode(
    @ToolParam(description = "Programming language: java, python, javascript, typescript, sql, go, rust, cpp") String language,
    @ToolParam(description = "Complete source code to execute") String code,
    @ToolParam(description = "Standard input for the program (optional)", required = false) String stdin
) { ... }
```

### Docker 沙箱实现说明

- **镜像**：预构建 `code-craftsman-sandbox:latest`，包含 JDK 21、Python 3.12、Node 22
- **执行**：`docker run --rm --network=none --memory=256m --cpus=1 -e TIMEOUT=30 code-craftsman-sandbox`
- **安全**：禁用网络（`--network=none`），只读挂载宿主机文件系统
- **回退**：Docker 不可用时，降级为 `ProcessBuilder` 本地执行（TerminalOperationTool 模式）

---

## 2. readFile — 读取文件内容

### 功能描述

读取项目工作目录下的文件内容，支持指定行范围读取大文件。

### 入参 Schema

```json
{
  "type": "object",
  "properties": {
    "filePath": {
      "type": "string",
      "description": "文件相对路径（相对于项目工作目录），例如: src/main/java/com/ry/ryaiagent/controller/AiController.java"
    },
    "startLine": {
      "type": "integer",
      "description": "起始行号（从 1 开始），不传则从头读取"
    },
    "endLine": {
      "type": "integer",
      "description": "结束行号（包含），不传则读到末尾"
    }
  },
  "required": ["filePath"]
}
```

### 出参 Schema

```json
{
  "type": "object",
  "properties": {
    "content": {
      "type": "string",
      "description": "文件内容"
    },
    "totalLines": {
      "type": "integer",
      "description": "文件总行数"
    },
    "filePath": {
      "type": "string",
      "description": "实际读取的文件路径"
    }
  }
}
```

### Java @Tool 注解定义

```java
@Tool(description = "Read file content from the project workspace. "
    + "Supports reading specific line ranges for large files.")
public String readFile(
    @ToolParam(description = "File path relative to the project workspace, e.g. src/main/java/com/ry/ryaiagent/controller/AiController.java") String filePath,
    @ToolParam(description = "Start line number (1-based), omit to read from beginning", required = false) Integer startLine,
    @ToolParam(description = "End line number (inclusive), omit to read to the end", required = false) Integer endLine
) { ... }
```

### 安全约束

- 路径必须在 `app.file.workspace-dir` 配置的工作目录下
- 禁止路径穿越（`../`、`..\\`）
- 禁止读取 `.env`、`*.key`、`*.pem`、`*.p12` 等敏感文件

---

## 3. writeFile — 写入文件内容

### 功能描述

向项目工作目录写入文件内容，支持新建和覆盖。

### 入参 Schema

```json
{
  "type": "object",
  "properties": {
    "filePath": {
      "type": "string",
      "description": "文件相对路径（相对于项目工作目录），例如: src/main/java/com/example/NewService.java"
    },
    "content": {
      "type": "string",
      "description": "要写入的完整文件内容"
    },
    "overwrite": {
      "type": "boolean",
      "description": "是否覆盖已存在的文件，默认 false（文件已存在时返回错误）"
    }
  },
  "required": ["filePath", "content"]
}
```

### 出参 Schema

```json
{
  "type": "object",
  "properties": {
    "success": {
      "type": "boolean",
      "description": "是否写入成功"
    },
    "filePath": {
      "type": "string",
      "description": "实际写入的文件路径"
    },
    "linesWritten": {
      "type": "integer",
      "description": "写入的行数"
    }
  }
}
```

### Java @Tool 注解定义

```java
@Tool(description = "Write content to a file in the project workspace. "
    + "By default, does not overwrite existing files unless overwrite=true.")
public String writeFile(
    @ToolParam(description = "File path relative to the project workspace, e.g. src/main/java/com/example/NewService.java") String filePath,
    @ToolParam(description = "Complete file content to write") String content,
    @ToolParam(description = "Whether to overwrite existing file, default false", required = false) Boolean overwrite
) { ... }
```

### 安全约束

- 路径必须在 `app.file.workspace-dir` 配置的工作目录下
- 禁止路径穿越（`../`、`..\\`）
- 禁止写入 `.env`、`*.sh`、`*.bat` 等可执行脚本
- 单次写入文件大小限制 1MB

---

## 4. searchStackOverflow — 联网搜索技术问题

### 功能描述

搜索 Stack Overflow 和技术博客，获取与编程问题相关的解决方案。  
使用 Stack Overflow API 或 SearchAPI 进行搜索。

### 入参 Schema

```json
{
  "type": "object",
  "properties": {
    "query": {
      "type": "string",
      "description": "搜索关键词，例如: 'Spring Boot async exception handling' 或 'Python pandas groupby aggregate'"
    },
    "language": {
      "type": "string",
      "description": "编程语言过滤（可选），用于缩小搜索范围",
      "enum": ["java", "python", "javascript", "typescript", "go", "rust", "cpp", "sql"]
    },
    "limit": {
      "type": "integer",
      "description": "返回结果数量，默认 5，最大 10",
      "minimum": 1,
      "maximum": 10
    }
  },
  "required": ["query"]
}
```

### 出参 Schema

```json
{
  "type": "object",
  "properties": {
    "results": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "title": {
            "type": "string",
            "description": "问题标题"
          },
          "url": {
            "type": "string",
            "description": "问题链接"
          },
          "answer": {
            "type": "string",
            "description": "最高赞回答摘要"
          },
          "score": {
            "type": "integer",
            "description": "回答得分"
          }
        }
      },
      "description": "搜索结果列表"
    },
    "totalFound": {
      "type": "integer",
      "description": "总匹配结果数"
    }
  }
}
```

### Java @Tool 注解定义

```java
@Tool(description = "Search Stack Overflow for programming solutions. "
    + "Returns top-voted answers with code snippets.")
public String searchStackOverflow(
    @ToolParam(description = "Search query, e.g. 'Spring Boot async exception handling'") String query,
    @ToolParam(description = "Programming language filter: java, python, javascript, typescript, go, rust, cpp, sql", required = false) String language,
    @ToolParam(description = "Max number of results, default 5, max 10", required = false) Integer limit
) { ... }
```

### 实现方案

- **主方案**：使用 SearchAPI (<https://www.searchapi.io/>) 搜索 Stack Overflow
- **备选方案**：使用 Stack Exchange API (<https://api.stackexchange.com/>) 直接搜索
- **降级方案**：使用 WebScrapingTool 抓取 Google 搜索结果
- **配置**：API Key 通过 `app.search.api-key` 配置

---

## Next Step Prompt（下一步提示词）

```
Analyze the current task progress and decide the next action:
1. If you need to read existing code, use readFile
2. If you need to write or modify code, use writeFile
3. If you need to verify code, use executeCode
4. If you need to search for solutions, use searchStackOverflow
5. If the task is complete, use doTerminate

Always explain your reasoning before taking action.
```
