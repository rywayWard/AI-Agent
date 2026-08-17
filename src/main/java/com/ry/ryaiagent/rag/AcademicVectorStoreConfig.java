package com.ry.ryaiagent.rag;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 学术向量存储配置
 * 配置 PGVector academic_vectors 表，用于学术知识库的向量检索
 */
@Configuration
@Lazy
@Slf4j
public class AcademicVectorStoreConfig {

    @Value("${app.academic-researcher.vector-store.table-name:academic_vectors}")
    private String vectorTableName;

    @Value("${app.academic-researcher.vector-store.dimensions:1536}")
    private int dimensions;

    @Value("${app.academic-researcher.vector-store.distance-type:COSINE_DISTANCE}")
    private String distanceType;

    @Value("${app.academic-researcher.vector-store.index-type:HNSW}")
    private String indexType;

    @Value("${app.academic-researcher.vector-store.schema-name:public}")
    private String schemaName;

    @Value("${app.academic-researcher.vector-store.max-document-batch-size:10000}")
    private int maxDocumentBatchSize;

    @Value("${app.academic-researcher.vector-store.initialize-schema:true}")
    private boolean initializeSchema;

    /**
     * 创建学术向量存储实例
     * 使用独立的表 academic_vectors，与恋爱大师的 vector_store 隔离
     */
    @Bean("academicVectorStore")
    public VectorStore academicVectorStore(JdbcTemplate jdbcTemplate, EmbeddingModel dashscopeEmbeddingModel) {
        log.info("Initializing academic vector store: table={}, dimensions={}", vectorTableName, dimensions);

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

        log.info("Academic vector store initialized: table={}", vectorTableName);
        return vectorStore;
    }
}
