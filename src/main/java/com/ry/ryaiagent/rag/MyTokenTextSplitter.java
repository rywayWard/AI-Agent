package com.ry.ryaiagent.rag;

import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 自定义基于 Token 的切词器
 */
@Component
class MyTokenTextSplitter {

    @Value("${app.love-app.rag.chunk-size:200}")
    private int chunkSize;

    @Value("${app.love-app.rag.overlap:100}")
    private int overlap;

    public List<Document> splitDocuments(List<Document> documents) {
        TokenTextSplitter splitter = new TokenTextSplitter();
        return splitter.apply(documents);
    }

    public List<Document> splitCustomized(List<Document> documents) {
        TokenTextSplitter splitter = new TokenTextSplitter(chunkSize, overlap, 10, 5000, true);
        return splitter.apply(documents);
    }
}
