# Academic Researcher Agent - 工具入出参 Schema

## 工具总览

| 工具名                 | 用途         | 入参                                   | 出参                                           |
| ------------------- | ---------- | ------------------------------------ | -------------------------------------------- |
| `searchPapers`      | 搜索学术论文     | query, source?, yearFrom?, yearTo?, maxResults? | papers[{id, title, authors, year, abstract, url, citationCount, source}] |
| `parsePDF`          | 解析 PDF 论文  | filePath, extractImages?, extractTables? | title, authors, abstract, sections[{heading, content}], references[], tables[], images[] |
| `generateReport`    | 生成 PDF 综述报告 | title, content, format?, template?, outputPath? | success, filePath, pageCount, fileSize |
| `searchKnowledgeBase` | 检索本地知识库    | query, topK?, similarityThreshold? | documents[{content, metadata, score}] |
| `doTerminate`       | 终止 Agent 循环 | reason                               | message                                      |

---

## 1. searchPapers — 学术论文搜索

### 功能描述

通过 arXiv API 和 PubMed API 搜索学术论文，获取标题、摘要、作者、引用数等信息。
支持按年份范围、来源数据库过滤，返回结构化论文列表。

### 入参 Schema

```json
{
  "type": "object",
  "properties": {
    "query": {
      "type": "string",
      "description": "搜索关键词，例如: 'transformer attention mechanism' 或 'CRISPR gene editing efficiency'"
    },
    "source": {
      "type": "string",
      "description": "搜索来源数据库（可选），默认同时搜索所有来源",
      "enum": ["arxiv", "pubmed", "all"]
    },
    "yearFrom": {
      "type": "integer",
      "description": "起始年份（可选），用于过滤论文发表年份",
      "minimum": 1900,
      "maximum": 2030
    },
    "yearTo": {
      "type": "integer",
      "description": "截止年份（可选），用于过滤论文发表年份",
      "minimum": 1900,
      "maximum": 2030
    },
    "maxResults": {
      "type": "integer",
      "description": "返回结果数量，默认 10，最大 20",
      "minimum": 1,
      "maximum": 20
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
    "papers": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "id": {
            "type": "string",
            "description": "论文唯一标识，arXiv ID 或 PubMed PMID"
          },
          "title": {
            "type": "string",
            "description": "论文标题"
          },
          "authors": {
            "type": "array",
            "items": { "type": "string" },
            "description": "作者列表"
          },
          "year": {
            "type": "integer",
            "description": "发表年份"
          },
          "abstract": {
            "type": "string",
            "description": "论文摘要"
          },
          "url": {
            "type": "string",
            "description": "论文链接"
          },
          "citationCount": {
            "type": "integer",
            "description": "引用次数（-1 表示不可用）"
          },
          "source": {
            "type": "string",
            "description": "来源数据库",
            "enum": ["arxiv", "pubmed"]
          },
          "evidenceLevel": {
            "type": "string",
            "description": "证据等级",
            "enum": ["A", "B", "C", "D"]
          }
        }
      },
      "description": "论文列表"
    },
    "totalFound": {
      "type": "integer",
      "description": "总匹配结果数"
    },
    "source": {
      "type": "string",
      "description": "实际搜索来源"
    }
  }
}
```

### Java @Tool 注解定义

```java
@Tool(description = "Search academic papers from arXiv and PubMed. "
    + "Returns structured paper metadata including title, authors, abstract, citation count. "
    + "Supports year range filtering and source selection.")
public String searchPapers(
    @ToolParam(description = "Search query, e.g. 'transformer attention mechanism' or 'CRISPR gene editing'") String query,
    @ToolParam(description = "Source database: arxiv, pubmed, or all (default: all)", required = false) String source,
    @ToolParam(description = "Start year filter (e.g. 2020)", required = false) Integer yearFrom,
    @ToolParam(description = "End year filter (e.g. 2024)", required = false) Integer yearTo,
    @ToolParam(description = "Max results, default 10, max 20", required = false) Integer maxResults
) { ... }
```

### 实现方案

- **arXiv 搜索**：使用 arXiv API (`http://export.arxiv.org/api/query`)，支持全文搜索
- **PubMed 搜索**：使用 NCBI E-utilities API (`https://eutils.ncbi.nlm.nih.gov/entrez/eutils/`)
- **搜索策略**：先并行调用两个 API，然后合并去重
- **引用数获取**：arXiv 通过 Semantic Scholar API 补充引用数；PubMed 通过 Europe PMC API 补充
- **降级方案**：API 不可用时，使用 CrossRef API 搜索 DOI

---

## 2. parsePDF — 解析 PDF 论文

### 功能描述

解析用户上传的 PDF 论文文件，提取结构化内容：标题、作者、摘要、章节、表格、图片引用、参考文献列表。
支持单栏和双栏论文排版。

### 入参 Schema

```json
{
  "type": "object",
  "properties": {
    "filePath": {
      "type": "string",
      "description": "PDF 文件路径（相对于学术工作目录），例如: papers/attention-is-all-you-need.pdf"
    },
    "extractImages": {
      "type": "boolean",
      "description": "是否提取图片信息（可选，默认 false，提取图片较耗时）"
    },
    "extractTables": {
      "type": "boolean",
      "description": "是否提取表格数据（可选，默认 true）"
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
    "title": {
      "type": "string",
      "description": "论文标题"
    },
    "authors": {
      "type": "array",
      "items": { "type": "string" },
      "description": "作者列表"
    },
    "abstract": {
      "type": "string",
      "description": "论文摘要"
    },
    "sections": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "heading": { "type": "string", "description": "章节标题" },
          "content": { "type": "string", "description": "章节内容" }
        }
      },
      "description": "论文章节列表"
    },
    "references": {
      "type": "array",
      "items": { "type": "string" },
      "description": "参考文献列表"
    },
    "tables": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "caption": { "type": "string", "description": "表格标题" },
          "data": { "type": "string", "description": "表格内容（Markdown 格式）" }
        }
      },
      "description": "提取的表格数据"
    },
    "images": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "caption": { "type": "string", "description": "图片标题" },
          "page": { "type": "integer", "description": "所在页码" }
        }
      },
      "description": "图片信息列表"
    },
    "pageCount": {
      "type": "integer",
      "description": "总页数"
    },
    "filePath": {
      "type": "string",
      "description": "解析的文件路径"
    }
  }
}
```

### Java @Tool 注解定义

```java
@Tool(description = "Parse a PDF academic paper and extract structured content. "
    + "Extracts title, authors, abstract, sections, tables, references. "
    + "Supports single-column and double-column layouts.")
public String parsePDF(
    @ToolParam(description = "PDF file path relative to the academic workspace, e.g. papers/attention-is-all-you-need.pdf") String filePath,
    @ToolParam(description = "Whether to extract image info (slower, default false)", required = false) Boolean extractImages,
    @ToolParam(description = "Whether to extract table data (default true)", required = false) Boolean extractTables
) { ... }
```

### 实现方案

- **PDF 解析库**：Apache PDFBox（文本提取 + 表格识别）+ Grobid（学术 PDF 结构化解析，可选）
- **文本提取**：使用 PDFBox 的 PDFTextStripper，按页提取
- **章节识别**：基于字体大小和加粗模式自动识别标题层级
- **表格提取**：使用 Tabula（Java 版）或 PDFBox 的表格区域检测
- **参考文献**：基于正则匹配 "References" 章节后的编号列表
- **安全约束**：仅允许读取学术工作目录下的 PDF 文件

---

## 3. generateReport — 生成 PDF 综述报告

### 功能描述

将研究内容整理为结构化的 PDF 学术综述报告，包含封面、目录、章节、引用、参考文献列表。
支持自定义模板和输出格式。

### 入参 Schema

```json
{
  "type": "object",
  "properties": {
    "title": {
      "type": "string",
      "description": "报告标题，例如: '大语言模型在医学领域的应用综述'"
    },
    "content": {
      "type": "string",
      "description": "报告正文内容（Markdown 格式），包含所有章节和引用"
    },
    "format": {
      "type": "string",
      "description": "输出格式（可选，默认 pdf）",
      "enum": ["pdf", "markdown", "html"]
    },
    "template": {
      "type": "string",
      "description": "报告模板（可选，默认 academic）",
      "enum": ["academic", "brief", "detailed"]
    },
    "outputPath": {
      "type": "string",
      "description": "输出文件路径（可选，默认自动生成到 reports/ 目录）"
    }
  },
  "required": ["title", "content"]
}
```

### 出参 Schema

```json
{
  "type": "object",
  "properties": {
    "success": {
      "type": "boolean",
      "description": "是否生成成功"
    },
    "filePath": {
      "type": "string",
      "description": "生成的文件路径"
    },
    "pageCount": {
      "type": "integer",
      "description": "总页数"
    },
    "fileSize": {
      "type": "integer",
      "description": "文件大小（字节）"
    }
  }
}
```

### Java @Tool 注解定义

```java
@Tool(description = "Generate a structured academic survey report in PDF format. "
    + "Includes cover page, table of contents, sections with citations, and reference list. "
    + "Supports academic, brief, and detailed templates.")
public String generateReport(
    @ToolParam(description = "Report title, e.g. 'Survey on LLM Applications in Medicine'") String title,
    @ToolParam(description = "Report content in Markdown format with all sections and citations") String content,
    @ToolParam(description = "Output format: pdf, markdown, or html (default: pdf)", required = false) String format,
    @ToolParam(description = "Report template: academic, brief, or detailed (default: academic)", required = false) String template,
    @ToolParam(description = "Output file path (auto-generated to reports/ if omitted)", required = false) String outputPath
) { ... }
```

### 实现方案

- **PDF 生成**：使用 iText 或 Apache PDFBox 动态生成
- **Markdown → PDF**：使用 Flexmark 解析 Markdown，再通过 iText 渲染为 PDF
- **模板系统**：
  - `academic`：完整学术格式（封面、目录、摘要、正文、参考文献）
  - `brief`：简洁格式（标题、正文、参考文献）
  - `detailed`：详细格式（含图表、附录）
- **中文字体**：内嵌 Noto Sans SC 字体，确保中文渲染正确
- **安全约束**：输出路径限制在学术工作目录下

---

## 4. searchKnowledgeBase — 检索本地知识库

### 功能描述

从本地 PGVector 学术向量库（academic_vectors）中检索相关文献片段。
使用向量相似度搜索，支持阈值过滤和 Top-K 配置。

### 入参 Schema

```json
{
  "type": "object",
  "properties": {
    "query": {
      "type": "string",
      "description": "检索查询，例如: 'transformer 自注意力机制的工作原理'"
    },
    "topK": {
      "type": "integer",
      "description": "返回最相关的 K 个结果，默认 5，最大 20",
      "minimum": 1,
      "maximum": 20
    },
    "similarityThreshold": {
      "type": "number",
      "description": "相似度阈值（0.0-1.0），低于此阈值的结果将被过滤，默认 0.7",
      "minimum": 0.0,
      "maximum": 1.0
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
    "documents": {
      "type": "array",
      "items": {
        "type": "object",
        "properties": {
          "content": {
            "type": "string",
            "description": "文档片段内容"
          },
          "metadata": {
            "type": "object",
            "properties": {
              "source": { "type": "string", "description": "来源（论文标题或文件名）" },
              "authors": { "type": "string", "description": "作者" },
              "year": { "type": "integer", "description": "年份" },
              "evidenceLevel": { "type": "string", "description": "证据等级" },
              "chunkIndex": { "type": "integer", "description": "分块索引" }
            }
          },
          "score": {
            "type": "number",
            "description": "相似度得分（0.0-1.0）"
          }
        }
      },
      "description": "检索到的文档片段列表"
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
@Tool(description = "Search the local academic knowledge base (PGVector) for relevant literature. "
    + "Uses vector similarity search with configurable top-K and similarity threshold. "
    + "Searches the academic_vectors table.")
public String searchKnowledgeBase(
    @ToolParam(description = "Search query, e.g. 'transformer self-attention mechanism'") String query,
    @ToolParam(description = "Top-K results, default 5, max 20", required = false) Integer topK,
    @ToolParam(description = "Similarity threshold (0.0-1.0), default 0.7", required = false) Double similarityThreshold
) { ... }
```

### 实现方案

- **向量存储**：使用 Spring AI 的 PgVectorStore，指定表名 `academic_vectors`
- **Embedding 模型**：DashScope text-embedding-v2（与项目现有配置一致）
- **搜索方式**：余弦相似度（COSINE_DISTANCE），HNSW 索引加速
- **入库流程**：parsePDF 解析后自动分块 → DashScope Embedding → PGVector 存储
- **幂等 Embedding**：基于论文 DOI/arXiv ID + chunkIndex 做去重，避免重复入库

---

## Next Step Prompt（下一步提示词）

```
Analyze the current research task and decide the next action:
1. If you need to search local literature, use searchKnowledgeBase
2. If local results are insufficient, use searchPapers to search arXiv/PubMed
3. If you need to parse an uploaded PDF paper, use parsePDF
4. If research is complete and you need to generate a report, use generateReport
5. If the task is complete, use doTerminate

Always explain your reasoning before taking action. Ensure all claims are backed by citations.
```
