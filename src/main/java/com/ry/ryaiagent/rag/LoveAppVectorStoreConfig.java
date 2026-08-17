package com.ry.ryaiagent.rag;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

/**
 * 恋爱大师向量数据库配置
 * 使用 PGVector 存储到阿里云 RDS PostgreSQL，持久化向量数据
 * @Lazy 延迟加载：首次访问恋爱大师接口时才连接数据库建表
 */
@Configuration
@Lazy
@Slf4j
public class LoveAppVectorStoreConfig {

    @Value("${app.love-app.vector-store.table-name:love_app_vectors}")
    private String vectorTableName;

    @Value("${app.love-app.vector-store.dimensions:1536}")
    private int dimensions;

    @Value("${app.love-app.vector-store.distance-type:COSINE_DISTANCE}")
    private String distanceType;

    @Value("${app.love-app.vector-store.index-type:HNSW}")
    private String indexType;

    @Value("${app.love-app.vector-store.initialize-schema:true}")
    private boolean initializeSchema;

    @Value("${app.love-app.vector-store.schema-name:public}")
    private String schemaName;

    @Value("${app.love-app.vector-store.max-document-batch-size:10000}")
    private int maxDocumentBatchSize;

    @Value("${app.love-app.vector-store.clean-on-start:true}")
    private boolean cleanOnStart;

    @Resource
    private LoveAppDocumentLoader loveAppDocumentLoader;

    @Resource
    private MyTokenTextSplitter myTokenTextSplitter;

    @Resource
    private MyKeywordEnricher myKeywordEnricher;

    @Bean
    @Primary
    VectorStore loveAppVectorStore(JdbcTemplate jdbcTemplate, EmbeddingModel dashscopeEmbeddingModel) {
        log.info("Initializing loveApp vector store with PGVector (table={})", vectorTableName);

        PgVectorStore.PgDistanceType pgDistanceType = PgVectorStore.PgDistanceType.valueOf(distanceType);
        PgVectorStore.PgIndexType pgIndexType = PgVectorStore.PgIndexType.valueOf(indexType);

        VectorStore vectorStore = PgVectorStore.builder(jdbcTemplate, dashscopeEmbeddingModel)
                .dimensions(dimensions)
                .distanceType(pgDistanceType)
                .indexType(pgIndexType)
                .initializeSchema(initializeSchema)
                .schemaName(schemaName)
                .vectorTableName(vectorTableName)
                .maxDocumentBatchSize(maxDocumentBatchSize)
                .build();

        // 清空旧数据，避免重复入库（Bean 初始化时执行）
        if (cleanOnStart) {
            int deleted = jdbcTemplate.update("DELETE FROM " + vectorTableName);
            log.info("LoveApp cleared {} old records from {}", deleted, vectorTableName);
        }

        // 加载文档
        List<Document> documentList = loveAppDocumentLoader.loadMarkdowns();
        log.info("LoveApp loaded {} raw documents from markdown files", documentList.size());

        // 第一步：自主切分文档（按 200 token 分块，100 overlap）
        List<Document> splitDocuments = myTokenTextSplitter.splitCustomized(documentList);
        log.info("LoveApp split into {} chunks", splitDocuments.size());

        // 第二步：自动补充关键词元信息（对切分后的文档增强）
        List<Document> enrichedDocuments = myKeywordEnricher.enrichDocuments(splitDocuments);
        log.info("LoveApp enriched {} chunks with keywords", enrichedDocuments.size());

        // 第三步：将切分+增强后的文档分批入库（DashScope Embedding API 单次最多 25 条）
        int batchSize = 25;
        for (int i = 0; i < enrichedDocuments.size(); i += batchSize) {
            List<Document> batch = enrichedDocuments.subList(i, Math.min(i + batchSize, enrichedDocuments.size()));
            vectorStore.add(batch);
            log.info("LoveApp embedded batch {}/{} ({} docs)", (i / batchSize) + 1,
                    (enrichedDocuments.size() + batchSize - 1) / batchSize, batch.size());
        }

        log.info("LoveApp vector store initialized: {} raw docs → {} chunks loaded", documentList.size(), enrichedDocuments.size());
        return vectorStore;
    }
}
