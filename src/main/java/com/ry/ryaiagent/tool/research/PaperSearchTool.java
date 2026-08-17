package com.ry.ryaiagent.tool.research;

import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.ry.ryaiagent.rag.AcademicKnowledgeBase;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 学术论文搜索工具
 * 支持 arXiv API、PubMed API 和 Semantic Scholar API 并行搜索
 * 搜索结果自动缓存到本地 PGVector 知识库
 * 返回结构化论文元数据（标题、作者、摘要、引用数、证据等级）
 */
@Slf4j
public class PaperSearchTool {

    private final boolean arxivEnabled;
    private final String arxivBaseUrl;
    private final int arxivTimeout;

    private final boolean pubmedEnabled;
    private final String pubmedBaseUrl;
    private final String pubmedApiKey;
    private final int pubmedTimeout;

    private final boolean semanticScholarEnabled;
    private final String semanticScholarBaseUrl;
    private final String semanticScholarApiKey;
    private final int semanticScholarTimeout;

    private final AcademicKnowledgeBase knowledgeBase;

    public PaperSearchTool(boolean arxivEnabled, String arxivBaseUrl, int arxivTimeout,
                           boolean pubmedEnabled, String pubmedBaseUrl, String pubmedApiKey, int pubmedTimeout,
                           boolean semanticScholarEnabled, String semanticScholarBaseUrl,
                           String semanticScholarApiKey, int semanticScholarTimeout,
                           AcademicKnowledgeBase knowledgeBase) {
        this.arxivEnabled = arxivEnabled;
        this.arxivBaseUrl = arxivBaseUrl;
        this.arxivTimeout = arxivTimeout;
        this.pubmedEnabled = pubmedEnabled;
        this.pubmedBaseUrl = pubmedBaseUrl;
        this.pubmedApiKey = pubmedApiKey;
        this.pubmedTimeout = pubmedTimeout;
        this.semanticScholarEnabled = semanticScholarEnabled;
        this.semanticScholarBaseUrl = semanticScholarBaseUrl;
        this.semanticScholarApiKey = semanticScholarApiKey;
        this.semanticScholarTimeout = semanticScholarTimeout;
        this.knowledgeBase = knowledgeBase;
    }

    @Tool(description = "Search academic papers from arXiv, PubMed, and Semantic Scholar. "
            + "Returns structured paper metadata including title, authors, abstract, citation count. "
            + "Supports year range filtering and source selection. "
            + "Search results are automatically cached to local knowledge base for future retrieval. "
            + "Evidence levels: A=peer-reviewed journal, B=preprint, C=survey, D=informal.")
    public String searchPapers(
            @ToolParam(description = "Search query, e.g. 'transformer attention mechanism' or 'CRISPR gene editing'") String query,
            @ToolParam(description = "Source database: arxiv, pubmed, semanticscholar, or all (default: all)", required = false) String source,
            @ToolParam(description = "Start year filter (e.g. 2020)", required = false) Integer yearFrom,
            @ToolParam(description = "End year filter (e.g. 2024)", required = false) Integer yearTo,
            @ToolParam(description = "Max results, default 10, max 20", required = false) Integer maxResults
    ) {
        int max = (maxResults != null && maxResults > 0 && maxResults <= 20) ? maxResults : 10;
        String src = (source != null && !source.isEmpty()) ? source.toLowerCase() : "all";
        log.info("Searching papers: query='{}', source='{}', year={}-{}, max={}", query, src, yearFrom, yearTo, max);

        List<Map<String, Object>> allPapers = new ArrayList<>();

        // 1. arXiv 搜索
        if (("all".equals(src) || "arxiv".equals(src)) && arxivEnabled) {
            try {
                List<Map<String, Object>> arxivPapers = searchArxiv(query, yearFrom, yearTo, max);
                allPapers.addAll(arxivPapers);
                log.info("arXiv returned {} papers", arxivPapers.size());
            } catch (Exception e) {
                log.warn("arXiv search failed: {}", e.getMessage());
            }
        }

        // 2. PubMed 搜索
        if (("all".equals(src) || "pubmed".equals(src)) && pubmedEnabled) {
            try {
                List<Map<String, Object>> pubmedPapers = searchPubmed(query, yearFrom, yearTo, max);
                allPapers.addAll(pubmedPapers);
                log.info("PubMed returned {} papers", pubmedPapers.size());
            } catch (Exception e) {
                log.warn("PubMed search failed: {}", e.getMessage());
            }
        }

        // 3. Semantic Scholar 搜索
        if (("all".equals(src) || "semanticscholar".equals(src)) && semanticScholarEnabled) {
            try {
                List<Map<String, Object>> s2Papers = searchSemanticScholar(query, yearFrom, yearTo, max);
                allPapers.addAll(s2Papers);
                log.info("Semantic Scholar returned {} papers", s2Papers.size());
            } catch (Exception e) {
                log.warn("Semantic Scholar search failed: {}", e.getMessage());
            }
        }

        // 4. 去重（按标题相似度）
        List<Map<String, Object>> dedupedPapers = deduplicatePapers(allPapers);

        // 5. 使用 Semantic Scholar 批量补充引用数（仅对 citationCount=-1 的论文）
        if (semanticScholarEnabled) {
            enrichCitationData(dedupedPapers);
        }

        // 6. 限制结果数量
        if (dedupedPapers.size() > max) {
            dedupedPapers = dedupedPapers.subList(0, max);
        }

        // 7. 自动缓存搜索结果到本地知识库
        cacheSearchResults(dedupedPapers);

        return buildResult(dedupedPapers, allPapers.size(), src);
    }

    // ==================== arXiv 搜索 ====================

    /**
     * arXiv API 搜索
     * 使用 Atom XML 格式返回，解析为结构化数据
     */
    private List<Map<String, Object>> searchArxiv(String query, Integer yearFrom, Integer yearTo, int max) {
        StringBuilder urlBuilder = new StringBuilder(arxivBaseUrl);
        urlBuilder.append("?search_query=all:").append(URLEncoder.encode(query, StandardCharsets.UTF_8));
        urlBuilder.append("&start=0&max_results=").append(max);
        urlBuilder.append("&sortBy=relevance&sortOrder=descending");

        // 年份过滤（arXiv 不原生支持年份过滤，在结果中过滤）
        String response = HttpUtil.get(urlBuilder.toString(), arxivTimeout * 1000);
        log.info("arXiv API response length: {}", response.length());

        return parseArxivXml(response, yearFrom, yearTo);
    }

    /**
     * 解析 arXiv Atom XML 响应
     */
    private List<Map<String, Object>> parseArxivXml(String xml, Integer yearFrom, Integer yearTo) {
        List<Map<String, Object>> papers = new ArrayList<>();
        try {
            String[] entries = xml.split("<entry>");
            for (int i = 1; i < entries.length; i++) {
                String entry = entries[i];
                Map<String, Object> paper = new HashMap<>();

                String title = extractXmlTag(entry, "title").replaceAll("\\s+", " ").trim();
                paper.put("title", title);

                String id = extractXmlTag(entry, "id");
                String arxivId = id.replaceAll(".*abs/", "").trim();
                if (arxivId.endsWith("/")) arxivId = arxivId.substring(0, arxivId.length() - 1);
                paper.put("id", "arXiv:" + arxivId);

                String summary = extractXmlTag(entry, "summary").replaceAll("\\s+", " ").trim();
                paper.put("abstract", summary.length() > 500 ? summary.substring(0, 500) + "..." : summary);

                List<String> authors = new ArrayList<>();
                String[] authorParts = entry.split("<author>");
                for (int j = 1; j < authorParts.length; j++) {
                    String authorName = extractXmlTag(authorParts[j], "name").trim();
                    if (!authorName.isEmpty()) {
                        authors.add(authorName);
                    }
                }
                paper.put("authors", authors);

                String published = extractXmlTag(entry, "published");
                int year = 0;
                try {
                    year = Integer.parseInt(published.substring(0, 4));
                } catch (Exception ignored) {
                }
                paper.put("year", year);

                if (yearFrom != null && year > 0 && year < yearFrom) continue;
                if (yearTo != null && year > 0 && year > yearTo) continue;

                paper.put("url", id.trim());
                paper.put("citationCount", -1);
                paper.put("source", "arxiv");
                paper.put("evidenceLevel", "B");

                papers.add(paper);
            }
        } catch (Exception e) {
            log.warn("Failed to parse arXiv XML: {}", e.getMessage());
        }
        return papers;
    }

    // ==================== PubMed 搜索 ====================

    /**
     * PubMed E-utilities API 搜索
     * 两步：先 esearch 获取 PMID 列表，再 efetch 获取摘要
     */
    private List<Map<String, Object>> searchPubmed(String query, Integer yearFrom, Integer yearTo, int max) {
        StringBuilder searchUrl = new StringBuilder(pubmedBaseUrl);
        searchUrl.append("/esearch.fcgi?db=pubmed&retmode=json");
        searchUrl.append("&term=").append(URLEncoder.encode(query, StandardCharsets.UTF_8));
        searchUrl.append("&retmax=").append(max);

        if (yearFrom != null || yearTo != null) {
            int from = yearFrom != null ? yearFrom : 1900;
            int to = yearTo != null ? yearTo : 2030;
            searchUrl.append("&mindate=").append(from).append("&maxdate=").append(to).append("&datetype=pdat");
        }

        if (pubmedApiKey != null && !pubmedApiKey.isEmpty()) {
            searchUrl.append("&api_key=").append(pubmedApiKey);
        }

        String searchResponse = HttpUtil.get(searchUrl.toString(), pubmedTimeout * 1000);
        List<String> pmids = extractPmids(searchResponse);

        if (pmids.isEmpty()) {
            return new ArrayList<>();
        }

        StringBuilder fetchUrl = new StringBuilder(pubmedBaseUrl);
        fetchUrl.append("/efetch.fcgi?db=pubmed&retmode=xml");
        fetchUrl.append("&id=").append(String.join(",", pmids));

        if (pubmedApiKey != null && !pubmedApiKey.isEmpty()) {
            fetchUrl.append("&api_key=").append(pubmedApiKey);
        }

        String fetchResponse = HttpUtil.get(fetchUrl.toString(), pubmedTimeout * 1000);
        return parsePubmedXml(fetchResponse);
    }

    /**
     * 从 esearch JSON 响应中提取 PMID 列表
     */
    private List<String> extractPmids(String jsonResponse) {
        List<String> pmids = new ArrayList<>();
        try {
            JSONObject json = JSONUtil.parseObj(jsonResponse);
            JSONObject esearchResult = json.getJSONObject("esearchresult");
            if (esearchResult != null) {
                JSONArray idList = esearchResult.getJSONArray("idlist");
                if (idList != null) {
                    for (int i = 0; i < idList.size(); i++) {
                        pmids.add(idList.getStr(i));
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to parse PubMed esearch response: {}", e.getMessage());
        }
        return pmids;
    }

    /**
     * 解析 PubMed XML 响应
     */
    private List<Map<String, Object>> parsePubmedXml(String xml) {
        List<Map<String, Object>> papers = new ArrayList<>();
        try {
            String[] articles = xml.split("<PubmedArticle>");
            for (int i = 1; i < articles.length; i++) {
                String article = articles[i];
                Map<String, Object> paper = new HashMap<>();

                String pmid = extractXmlTag(article, "PMID");
                paper.put("id", "PMID:" + pmid);

                String title = extractXmlTag(article, "ArticleTitle").replaceAll("\\s+", " ").trim();
                paper.put("title", title);

                String abstractText = extractXmlTag(article, "AbstractText").replaceAll("\\s+", " ").trim();
                paper.put("abstract", abstractText.length() > 500 ? abstractText.substring(0, 500) + "..." : abstractText);

                List<String> authors = new ArrayList<>();
                String[] authorParts = article.split("<Author>");
                for (int j = 1; j < authorParts.length; j++) {
                    String lastName = extractXmlTag(authorParts[j], "LastName").trim();
                    String foreName = extractXmlTag(authorParts[j], "ForeName").trim();
                    if (!lastName.isEmpty()) {
                        authors.add(foreName.isEmpty() ? lastName : foreName + " " + lastName);
                    }
                }
                paper.put("authors", authors);

                int year = 0;
                String pubDate = extractXmlTag(article, "PubDate");
                String yearStr = extractXmlTag(pubDate, "Year");
                if (yearStr.isEmpty()) {
                    yearStr = extractXmlTag(pubDate, "MedlineDate");
                    if (yearStr.length() >= 4) {
                        yearStr = yearStr.substring(0, 4);
                    }
                }
                try {
                    year = Integer.parseInt(yearStr.trim());
                } catch (Exception ignored) {
                }
                paper.put("year", year);

                paper.put("url", "https://pubmed.ncbi.nlm.nih.gov/" + pmid + "/");
                paper.put("citationCount", -1);
                paper.put("source", "pubmed");
                paper.put("evidenceLevel", "A");

                papers.add(paper);
            }
        } catch (Exception e) {
            log.warn("Failed to parse PubMed XML: {}", e.getMessage());
        }
        return papers;
    }

    // ==================== Semantic Scholar 搜索 ====================

    /**
     * Semantic Scholar API 搜索
     * 支持 JSON 格式返回，包含引用数、影响力等元数据
     * API 文档: https://api.semanticscholar.org/api-docs/
     */
    private List<Map<String, Object>> searchSemanticScholar(String query, Integer yearFrom, Integer yearTo, int max) {
        StringBuilder urlBuilder = new StringBuilder(semanticScholarBaseUrl);
        urlBuilder.append("/paper/search?query=").append(URLEncoder.encode(query, StandardCharsets.UTF_8));
        urlBuilder.append("&limit=").append(max);
        urlBuilder.append("&fields=paperId,externalIds,title,authors,abstract,year,citationCount,referenceCount,influentialCitationCount,isOpenAccess,openAccessPdf,publicationTypes,fieldsOfStudy");

        // 年份过滤
        if (yearFrom != null) {
            urlBuilder.append("&year=").append(yearFrom).append("-");
            if (yearTo != null) {
                urlBuilder.append(yearTo);
            }
        } else if (yearTo != null) {
            urlBuilder.append("&year=-").append(yearTo);
        }

        Map<String, String> headers = new HashMap<>();
        if (semanticScholarApiKey != null && !semanticScholarApiKey.isEmpty()) {
            headers.put("x-api-key", semanticScholarApiKey);
        }

        String response = HttpUtil.createGet(urlBuilder.toString())
                .headerMap(headers, true)
                .timeout(semanticScholarTimeout * 1000)
                .execute()
                .body();

        log.info("Semantic Scholar API response length: {}", response.length());
        return parseSemanticScholarJson(response);
    }

    /**
     * 解析 Semantic Scholar JSON 响应
     */
    private List<Map<String, Object>> parseSemanticScholarJson(String json) {
        List<Map<String, Object>> papers = new ArrayList<>();
        try {
            JSONObject response = JSONUtil.parseObj(json);
            JSONArray dataArray = response.getJSONArray("data");

            if (dataArray == null) {
                log.warn("Semantic Scholar response has no 'data' field");
                return papers;
            }

            for (int i = 0; i < dataArray.size(); i++) {
                JSONObject paperObj = dataArray.getJSONObject(i);
                Map<String, Object> paper = new HashMap<>();

                // 论文 ID
                String paperId = paperObj.getStr("paperId", "");
                paper.put("id", "S2:" + paperId);

                // 从 externalIds 中提取 arXiv/PubMed ID
                JSONObject externalIds = paperObj.getJSONObject("externalIds");
                String primaryId = "S2:" + paperId;
                if (externalIds != null) {
                    if (externalIds.containsKey("ArXiv")) {
                        primaryId = "arXiv:" + externalIds.getStr("ArXiv");
                    } else if (externalIds.containsKey("PubMed")) {
                        primaryId = "PMID:" + externalIds.getStr("PubMed");
                    }
                }
                paper.put("id", primaryId);

                // 标题
                String title = paperObj.getStr("title", "").replaceAll("\\s+", " ").trim();
                paper.put("title", title);

                // 摘要
                String abstractText = paperObj.getStr("abstract", "");
                if (abstractText == null) abstractText = "";
                abstractText = abstractText.replaceAll("\\s+", " ").trim();
                paper.put("abstract", abstractText.length() > 500 ? abstractText.substring(0, 500) + "..." : abstractText);

                // 作者
                List<String> authorNames = new ArrayList<>();
                JSONArray authorsArray = paperObj.getJSONArray("authors");
                if (authorsArray != null) {
                    for (int j = 0; j < authorsArray.size(); j++) {
                        String name = authorsArray.getJSONObject(j).getStr("name", "").trim();
                        if (!name.isEmpty()) {
                            authorNames.add(name);
                        }
                    }
                }
                paper.put("authors", authorNames);

                // 年份
                int year = paperObj.getInt("year", 0);
                paper.put("year", year);

                // 引用数（Semantic Scholar 的核心价值）
                int citationCount = paperObj.getInt("citationCount", -1);
                paper.put("citationCount", citationCount);

                // 参考文献数
                int referenceCount = paperObj.getInt("referenceCount", -1);
                paper.put("referenceCount", referenceCount);

                // 高影响力引用数
                int influentialCitationCount = paperObj.getInt("influentialCitationCount", -1);
                paper.put("influentialCitationCount", influentialCitationCount);

                // URL
                paper.put("url", "https://www.semanticscholar.org/paper/" + paperId);

                // 开放获取
                boolean isOpenAccess = paperObj.getBool("isOpenAccess", false);
                paper.put("isOpenAccess", isOpenAccess);

                // PDF 链接
                JSONObject openAccessPdf = paperObj.getJSONObject("openAccessPdf");
                if (openAccessPdf != null) {
                    paper.put("pdfUrl", openAccessPdf.getStr("url", ""));
                }

                // 来源和证据等级
                paper.put("source", "semanticscholar");

                // 根据发表类型判断证据等级
                String evidenceLevel = determineEvidenceLevel(paperObj);
                paper.put("evidenceLevel", evidenceLevel);

                // 研究领域
                JSONArray fieldsOfStudy = paperObj.getJSONArray("fieldsOfStudy");
                if (fieldsOfStudy != null && !fieldsOfStudy.isEmpty()) {
                    List<String> fieldList = new ArrayList<>();
                    for (int k = 0; k < fieldsOfStudy.size(); k++) {
                        String field = fieldsOfStudy.getStr(k);
                        if (field != null && !field.isEmpty()) {
                            fieldList.add(field);
                        }
                    }
                    paper.put("fieldsOfStudy", fieldList);
                }

                papers.add(paper);
            }
        } catch (Exception e) {
            log.warn("Failed to parse Semantic Scholar JSON: {}", e.getMessage());
        }
        return papers;
    }

    /**
     * 根据 Semantic Scholar 的发表类型判断证据等级
     */
    private String determineEvidenceLevel(JSONObject paperObj) {
        JSONArray publicationTypes = paperObj.getJSONArray("publicationTypes");
        if (publicationTypes != null && !publicationTypes.isEmpty()) {
            for (int i = 0; i < publicationTypes.size(); i++) {
                String pubType = publicationTypes.getStr(i);
                if ("JournalArticle".equals(pubType) || "MetaAnalysis".equals(pubType)) {
                    return "A";  // 同行评审期刊
                }
                if ("Review".equals(pubType)) {
                    return "C";  // 综述
                }
                if ("Conference".equals(pubType)) {
                    return "B";  // 会议论文
                }
            }
        }
        // 默认 B 级（预印本/未分类）
        return "B";
    }

    // ==================== 引用数补充 ====================

    /**
     * 使用 Semantic Scholar 批量查询补充引用数
     * 对 citationCount=-1 的论文，通过 arXiv ID 或 PubMed ID 批量查询
     */
    private void enrichCitationData(List<Map<String, Object>> papers) {
        // 收集需要补充引用数的论文 ID
        List<String> s2Ids = new ArrayList<>();
        Map<String, Map<String, Object>> paperById = new HashMap<>();

        for (Map<String, Object> paper : papers) {
            if (paper.get("citationCount") != null && ((Number) paper.get("citationCount")).intValue() == -1) {
                String paperId = (String) paper.get("id");
                // 转换为 Semantic Scholar 可识别的格式
                String s2Id = convertToS2Id(paperId);
                if (s2Id != null) {
                    s2Ids.add(s2Id);
                    paperById.put(s2Id, paper);
                }
            }
        }

        if (s2Ids.isEmpty()) return;

        // 分批查询（每批最多 500 个）
        int batchSize = 500;
        for (int i = 0; i < s2Ids.size(); i += batchSize) {
            List<String> batch = s2Ids.subList(i, Math.min(i + batchSize, s2Ids.size()));
            enrichCitationDataBatch(batch, paperById);
        }
    }

    /**
     * 将论文 ID 转换为 Semantic Scholar 可识别的格式
     */
    private String convertToS2Id(String paperId) {
        if (paperId == null) return null;
        if (paperId.startsWith("arXiv:")) {
            return "ArXiv:" + paperId.substring(6);
        }
        if (paperId.startsWith("PMID:")) {
            return "PMID:" + paperId.substring(5);
        }
        if (paperId.startsWith("S2:")) {
            return paperId.substring(3);
        }
        return null;
    }

    /**
     * 批量查询引用数
     */
    private void enrichCitationDataBatch(List<String> s2Ids, Map<String, Map<String, Object>> paperById) {
        try {
            StringBuilder urlBuilder = new StringBuilder(semanticScholarBaseUrl);
            urlBuilder.append("/paper/batch?fields=paperId,externalIds,citationCount,influentialCitationCount,referenceCount");

            Map<String, String> headers = new HashMap<>();
            if (semanticScholarApiKey != null && !semanticScholarApiKey.isEmpty()) {
                headers.put("x-api-key", semanticScholarApiKey);
            }

            // 构建请求体
            JSONObject requestBody = new JSONObject();
            requestBody.set("ids", s2Ids);

            String response = HttpUtil.createPost(urlBuilder.toString())
                    .headerMap(headers, true)
                    .header("Content-Type", "application/json")
                    .body(requestBody.toString())
                    .timeout(semanticScholarTimeout * 1000)
                    .execute()
                    .body();

            log.info("Semantic Scholar batch citation response length: {}", response.length());

            // 解析响应
            JSONArray results = JSONUtil.parseArray(response);
            for (int i = 0; i < results.size(); i++) {
                JSONObject result = results.getJSONObject(i);
                if (result == null) continue;

                String paperId = result.getStr("paperId", "");
                int citationCount = result.getInt("citationCount", -1);
                int influentialCitationCount = result.getInt("influentialCitationCount", -1);
                int referenceCount = result.getInt("referenceCount", -1);

                // 通过 S2 paperId 或 externalIds 找到对应的原始论文
                Map<String, Object> matchedPaper = findMatchingPaper(result, paperById);
                if (matchedPaper != null) {
                    if (citationCount >= 0) {
                        matchedPaper.put("citationCount", citationCount);
                    }
                    if (influentialCitationCount >= 0) {
                        matchedPaper.put("influentialCitationCount", influentialCitationCount);
                    }
                    if (referenceCount >= 0) {
                        matchedPaper.put("referenceCount", referenceCount);
                    }
                    log.debug("Enriched citation data for {}: citationCount={}", matchedPaper.get("id"), citationCount);
                }
            }
        } catch (Exception e) {
            log.warn("Semantic Scholar batch citation enrichment failed: {}", e.getMessage());
        }
    }

    /**
     * 从批量查询结果中匹配原始论文
     */
    private Map<String, Object> findMatchingPaper(JSONObject s2Result, Map<String, Map<String, Object>> paperById) {
        // 1. 通过 S2 paperId 直接匹配
        String s2PaperId = s2Result.getStr("paperId", "");
        if (paperById.containsKey(s2PaperId)) {
            return paperById.get(s2PaperId);
        }

        // 2. 通过 externalIds 匹配
        JSONObject externalIds = s2Result.getJSONObject("externalIds");
        if (externalIds != null) {
            if (externalIds.containsKey("ArXiv")) {
                String arxivKey = "ArXiv:" + externalIds.getStr("ArXiv");
                if (paperById.containsKey(arxivKey)) {
                    return paperById.get(arxivKey);
                }
            }
            if (externalIds.containsKey("PubMed")) {
                String pubmedKey = "PMID:" + externalIds.getStr("PubMed");
                if (paperById.containsKey(pubmedKey)) {
                    return paperById.get(pubmedKey);
                }
            }
        }

        return null;
    }

    // ==================== 搜索结果自动缓存 ====================

    /**
     * 将搜索结果自动缓存到本地 PGVector 知识库
     * 仅缓存摘要，避免重复 API 调用
     */
    private void cacheSearchResults(List<Map<String, Object>> papers) {
        if (knowledgeBase == null) {
            log.debug("Knowledge base not available, skipping cache");
            return;
        }

        int cached = 0;
        int skipped = 0;

        for (Map<String, Object> paper : papers) {
            try {
                String paperId = (String) paper.get("id");
                if (paperId == null || paperId.isEmpty()) continue;

                // 检查是否已入库
                if (knowledgeBase.existsByPaperId(paperId)) {
                    skipped++;
                    continue;
                }

                // 提取元数据
                String title = (String) paper.getOrDefault("title", "");
                String abstractText = (String) paper.getOrDefault("abstract", "");

                // 没有摘要则跳过（无法生成有效 Embedding）
                if (abstractText == null || abstractText.isEmpty()) {
                    log.debug("Skipping paper {} (no abstract)", paperId);
                    continue;
                }

                // 作者列表转字符串
                Object authorsObj = paper.get("authors");
                String authors = formatAuthors(authorsObj);

                // 年份
                int year = 0;
                Object yearObj = paper.get("year");
                if (yearObj instanceof Number) {
                    year = ((Number) yearObj).intValue();
                }

                String source = (String) paper.getOrDefault("source", "unknown");
                String evidenceLevel = (String) paper.getOrDefault("evidenceLevel", "B");

                // 入库摘要
                knowledgeBase.ingestAbstract(paperId, title, authors, year, source, evidenceLevel, abstractText);
                cached++;

                log.debug("Cached paper: id='{}', title='{}'", paperId, title);

            } catch (Exception e) {
                log.warn("Failed to cache paper {}: {}", paper.get("id"), e.getMessage());
            }
        }

        log.info("Search results cached: {} new, {} already existed", cached, skipped);
    }

    /**
     * 将作者列表格式化为字符串
     */
    @SuppressWarnings("unchecked")
    private String formatAuthors(Object authorsObj) {
        if (authorsObj == null) return "";
        if (authorsObj instanceof List) {
            List<?> authors = (List<?>) authorsObj;
            if (authors.isEmpty()) return "";
            if (authors.size() <= 3) {
                return String.join(", ", (List<String>) authors);
            }
            return authors.get(0) + " et al.";
        }
        return authorsObj.toString();
    }

    // ==================== 通用工具方法 ====================

    /**
     * 提取 XML 标签内容
     */
    private String extractXmlTag(String xml, String tagName) {
        String openTag = "<" + tagName + ">";
        String closeTag = "</" + tagName + ">";
        int start = xml.indexOf(openTag);
        if (start < 0) return "";
        start += openTag.length();
        int end = xml.indexOf(closeTag, start);
        if (end < 0) return "";
        return xml.substring(start, end);
    }

    /**
     * 按标题去重（标题完全相同或高度相似）
     */
    private List<Map<String, Object>> deduplicatePapers(List<Map<String, Object>> papers) {
        List<Map<String, Object>> result = new ArrayList<>();
        List<String> seenTitles = new ArrayList<>();

        for (Map<String, Object> paper : papers) {
            String title = (String) paper.getOrDefault("title", "");
            boolean isDuplicate = false;
            for (String seen : seenTitles) {
                String normalized1 = title.toLowerCase().replaceAll("\\s+", "");
                String normalized2 = seen.toLowerCase().replaceAll("\\s+", "");
                if (normalized1.equals(normalized2) || (normalized1.length() > 20 && normalized2.length() > 20
                        && normalized1.contains(normalized2.substring(0, 20)))) {
                    isDuplicate = true;
                    // 如果是重复的，优先保留有引用数的版本
                    if (!isDuplicate) continue;
                    // 如果新版本有引用数而旧版本没有，替换
                    Map<String, Object> existingPaper = result.stream()
                            .filter(p -> seen.equals(p.getOrDefault("title", "")))
                            .findFirst().orElse(null);
                    if (existingPaper != null) {
                        int existingCitation = existingPaper.get("citationCount") instanceof Number
                                ? ((Number) existingPaper.get("citationCount")).intValue() : -1;
                        int newCitation = paper.get("citationCount") instanceof Number
                                ? ((Number) paper.get("citationCount")).intValue() : -1;
                        if (newCitation > existingCitation) {
                            result.remove(existingPaper);
                            isDuplicate = false;
                        }
                    }
                    break;
                }
            }
            if (!isDuplicate) {
                result.add(paper);
                seenTitles.add(title);
            }
        }
        return result;
    }

    /**
     * 构建搜索结果 JSON
     */
    private String buildResult(List<Map<String, Object>> papers, int totalFound, String source) {
        Map<String, Object> result = new HashMap<>();
        result.put("papers", papers);
        result.put("totalFound", totalFound);
        result.put("source", source);
        try {
            return JSONUtil.toJsonStr(result);
        } catch (Exception e) {
            return "{\"papers\":[],\"totalFound\":0,\"source\":\"" + source + "\"}";
        }
    }
}
