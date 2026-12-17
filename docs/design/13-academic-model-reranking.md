# 13 学术 RAG 的独立模型重排

向量与词法负责召回，RRF 负责融合。独立的重排模型再直接判断问题与每个候选片段的匹配程度，把更相关的材料放到生成上下文前面。

```text
语义与词法召回 → RRF 候选 → 共享资料检查 → Model Studio Rerank → Top K
                                             ↓ 超时、异常或候选不合规
                                             原有候选顺序
```

| 决策 | 内容 |
| --- | --- |
| 默认配置 | 外部重排默认关闭。选择部署区域支持的模型和 HTTPS endpoint 后显式启用 |
| 输入边界 | 至多 20 个候选，查询最多 500 个码点，候选片段最多 1,500 个码点 |
| 数据范围 | 指定会话时跳过。仅发送来源明确为 arXiv、PubMed 或 OpenAlex 且无会话标识的片段。调用仍会将查询文本发给配置的供应商，部署时需考虑数据使用要求 |
| 返回校验 | 检查索引是否在候选范围内、是否重复，以及分值是否为有限数。保留原 `score` 和 `fusionScore`，使用 `rerankScore` 表示模型重排分数 |
| 降级 | 模型不可用、响应不完整或候选混有私有资料时，直接使用原排名。重排请求无自动重试 |

开启时设置 `ACADEMIC_RERANK_ENABLED=true`、`ACADEMIC_RERANK_ENDPOINT`、`DASHSCOPE_API_KEY`，必要时修改 `ACADEMIC_RERANK_MODEL`。endpoint 使用对应 Model Studio 工作空间的完整文本重排地址。

本地测试使用模拟 HTTP 校验请求和返回索引、供应商失败降级和私有候选跳过。真实收益需在固定语料和标注查询上比较融合基线与重排结果，再用离线脚本报告 Recall@K、MRR@K 及延时预算。当前没有用真实模型测量指标提升。

参考 [Model Studio Text Rerank API](https://www.alibabacloud.com/help/en/model-studio/text-rerank-api)。
