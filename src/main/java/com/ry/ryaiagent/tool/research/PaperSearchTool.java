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
 * 支持 arXiv API、PubMed API 和 OpenAlex API 并行搜索
 * 搜索结果自动缓存到本地 PGVector 知识库
 * 返回结构化论文元数据（标题、作者、摘要、引用数、证据等级）
 *
 * v3: 用 OpenAlex 替换 Semantic Scholar
 * - OpenAlex: 免费无需 Key，加 mailto 即可进 polite pool (10 RPS)
 * - 支持按引用数排序，搜索质量远好于 arXiv
 * - 250M+ 论文覆盖，引用数据齐全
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

    private final boolean openalexEnabled;
    private final String openalexBaseUrl;
    private final String openalexMailto;

    private final AcademicKnowledgeBase knowledgeBase;

    public PaperSearchTool(boolean arxivEnabled, String arxivBaseUrl, int arxivTimeout,
                           boolean pubmedEnabled, String pubmedBaseUrl, String pubmedApiKey, int pubmedTimeout,
                           boolean openalexEnabled, String openalexBaseUrl, String openalexMailto,
                           AcademicKnowledgeBase knowledgeBase) {
        this.arxivEnabled = arxivEnabled;
        this.arxivBaseUrl = arxivBaseUrl;
        this.arxivTimeout = arxivTimeout;
        this.pubmedEnabled = pubmedEnabled;
        this.pubmedBaseUrl = pubmedBaseUrl;
        this.pubmedApiKey = pubmedApiKey;
        this.pubmedTimeout = pubmedTimeout;
        this.openalexEnabled = openalexEnabled;
        this.openalexBaseUrl = openalexBaseUrl;
        this.openalexMailto = openalexMailto;
        this.knowledgeBase = knowledgeBase;
    }

    @Tool(description = "Search academic papers from arXiv, PubMed, and OpenAlex. "
            + "Returns structured paper metadata including title, authors, abstract, citation count. "
            + "Supports year range filtering and source selection. "
            + "Search results are automatically cached to local knowledge base for future retrieval. "
            + "Evidence levels: A=peer-reviewed journal, B=preprint, C=survey, D=informal. "
            + "Tip: use specific paper titles for best results from OpenAlex (citation-sorted).")
    public String searchPapers(
            @ToolParam(description = "Search query, e.g. 'transformer attention mechanism' or 'CRISPR gene editing'") String query,
            @ToolParam(description = "Source database: arxiv, pubmed, openalex, or all (default: all)", required = false) String source,
            @ToolParam(description = "Start year filter (e.g. 2020)", required = false) Integer yearFrom,
            @ToolParam(description = "End year filter (e.g. 2024)", required = false) Integer yearTo,
            @ToolParam(description = "Max results, default 10, max 20", required = false) Integer maxResults
    ) {
        int max = (maxResults != null && maxResults > 0 && maxResults <= 20) ? maxResults : 10;
        String src = (source != null && !source.isEmpty()) ? source.toLowerCase() : "all";
        log.info("Searching papers: query='{}', source='{}', year={}-{}, max={}", query, src, yearFrom, yearTo, max);

        List<Map<String, Object>> allPapers = new ArrayList<>();

        // 1. OpenAlex 搜索（优先，因为可以按引用数排序，搜索质量最好）
        if (("all".equals(src) || "openalex".equals(src)) && openalexEnabled) {
            try {
                List<Map<String, Object>> openalexPapers = searchOpenAlex(query, yearFrom, yearTo, max);
                allPapers.addAll(openalexPapers);
                log.info("OpenAlex returned {} papers", openalexPapers.size());
            } catch (Exception e) {
                log.warn("OpenAlex search failed: {}", e.getMessage());
            }
        }

        // 2. arXiv 搜索
        if (("all".equals(src) || "arxiv".equals(src)) && arxivEnabled) {
            try {
                List<Map<String, Object>> arxivPapers = searchArxiv(query, yearFrom, yearTo, max);
                allPapers.addAll(arxivPapers);
                log.info("arXiv returned {} papers", arxivPapers.size());
            } catch (Exception e) {
                log.warn("arXiv search failed: {}", e.getMessage());
            }
        }

        // 3. PubMed 搜索
        if (("all".equals(src) || "pubmed".equals(src)) && pubmedEnabled) {
            try {
                List<Map<String, Object>> pubmedPapers = searchPubmed(query, yearFrom, yearTo, max);
                allPapers.addAll(pubmedPapers);
                log.info("PubMed returned {} papers", pubmedPapers.size());
            } catch (Exception e) {
                log.warn("PubMed search failed: {}", e.getMessage());
            }
        }

        // 4. 去重（按标题相似度，OpenAlex 来源的优先）
        List<Map<String, Object>> dedupedPapers = deduplicatePapers(allPapers);

        // 5. 限制结果数量
        if (dedupedPapers.size() > max) {
            dedupedPapers = dedupedPapers.subList(0, max);
        }

        // 6. 自动缓存搜索结果到本地知识库
        cacheSearchResults(dedupedPapers);

        return buildResult(dedupedPapers, allPapers.size(), src);
    }

    // ==================== OpenAlex 搜索 ====================

    /**
     * OpenAlex API 搜索
     * 免费、无需 Key，加 mailto 进 polite pool (10 RPS)
     * 支持按引用数排序 → 搜索质量远好于 arXiv
     * API 文档: https://docs.openalex.org
     */
    private List<Map<String, Object>> searchOpenAlex(String query, Integer yearFrom, Integer yearTo, int max) {
        // 判断是否为标题式查询 → 用 title.search 精确匹配
        boolean isTitle = isTitleQuery(query);
        // OpenAlex 有效搜索字段：default.search / title.search / title_and_abstract.search
        // 注意：不能用 "search"（不是有效字段，API 会返回错误）
        String searchParam = isTitle ? "title.search" : "default.search";

        StringBuilder urlBuilder = new StringBuilder(openalexBaseUrl);
        urlBuilder.append("/works?");
        urlBuilder.append("filter=").append(searchParam).append(":").append(URLEncoder.encode(query, StandardCharsets.UTF_8));

        // 年份过滤
        if (yearFrom != null || yearTo != null) {
            String from = yearFrom != null ? String.valueOf(yearFrom) : "1900";
            String to = yearTo != null ? String.valueOf(yearTo) : "2030";
            urlBuilder.append(",publication_year:").append(from).append("-").append(to);
        }

        // 按引用数降序排列（OpenAlex 核心优势）
        urlBuilder.append("&sort=cited_by_count:desc");
        urlBuilder.append("&per_page=").append(max);
        // 只请求需要的字段，减少响应体积
        urlBuilder.append("&select=id,doi,title,publication_year,cited_by_count,type,authorships,abstract_inverted_index,primary_location,open_access,ids");

        // mailto 参数 → 进 polite pool (10 RPS)
        if (openalexMailto != null && !openalexMailto.isEmpty()) {
            urlBuilder.append("&mailto=").append(URLEncoder.encode(openalexMailto, StandardCharsets.UTF_8));
        }

        String response = HttpUtil.createGet(urlBuilder.toString())
                .setMaxRedirectCount(3)
                .timeout(30000)
                .execute()
                .body();

        log.info("OpenAlex API response length: {}, isTitle={}", response.length(), isTitle);

        return parseOpenAlexJson(response);
    }

    /**
     * 解析 OpenAlex JSON 响应
     */
    private List<Map<String, Object>> parseOpenAlexJson(String json) {
        List<Map<String, Object>> papers = new ArrayList<>();
        try {
            if (json == null || json.isEmpty()) {
                log.warn("OpenAlex returned empty response");
                return papers;
            }
            String trimmed = json.trim();
            if (!trimmed.startsWith("{")) {
                log.warn("OpenAlex returned non-JSON response: {}", trimmed.substring(0, Math.min(200, trimmed.length())));
                return papers;
            }

            JSONObject response = JSONUtil.parseObj(json);
            JSONArray results = response.getJSONArray("results");
            if (results == null || results.isEmpty()) {
                log.warn("OpenAlex returned no results");
                return papers;
            }

            for (int i = 0; i < results.size(); i++) {
                JSONObject workObj = results.getJSONObject(i);
                if (workObj == null) continue;

                Map<String, Object> paper = new HashMap<>();

                // 标题
                String title = workObj.getStr("title", "").replaceAll("\\s+", " ").trim();
                if (title.isEmpty()) continue;
                paper.put("title", title);

                // DOI / OpenAlex ID
                String doi = workObj.getStr("doi", "");
                JSONObject ids = workObj.getJSONObject("ids");
                String paperId = "";
                if (doi != null && !doi.isEmpty()) {
                    // doi 前缀可能带 https://doi.org/
                    paperId = doi.replace("https://doi.org/", "").replace("http://doi.org/", "");
                    paper.put("id", "DOI:" + paperId);
                } else if (ids != null && ids.containsKey("pmid")) {
                    paperId = ids.getStr("pmid");
                    paper.put("id", "PMID:" + paperId);
                } else {
                    String openalexId = workObj.getStr("id", "");
                    paperId = openalexId.replace("https://openalex.org/", "");
                    paper.put("id", "OpenAlex:" + paperId);
                }

                // 摘要（OpenAlex 用 inverted index 存储，需重建）
                String abstractText = reconstructAbstract(workObj.getJSONObject("abstract_inverted_index"));
                paper.put("abstract", abstractText.length() > 500 ? abstractText.substring(0, 500) + "..." : abstractText);

                // 作者
                List<String> authorNames = new ArrayList<>();
                JSONArray authorships = workObj.getJSONArray("authorships");
                if (authorships != null) {
                    for (int j = 0; j < authorships.size(); j++) {
                        JSONObject authorship = authorships.getJSONObject(j);
                        if (authorship == null) continue;
                        JSONObject author = authorship.getJSONObject("author");
                        if (author != null) {
                            String name = author.getStr("display_name", "").trim();
                            if (!name.isEmpty()) {
                                authorNames.add(name);
                            }
                        }
                    }
                }
                paper.put("authors", authorNames);

                // 年份
                int year = workObj.getInt("publication_year", 0);
                paper.put("year", year);

                // 引用数（OpenAlex 核心价值）
                int citationCount = workObj.getInt("cited_by_count", -1);
                paper.put("citationCount", citationCount);

                // URL
                if (doi != null && !doi.isEmpty()) {
                    paper.put("url", doi.startsWith("http") ? doi : "https://doi.org/" + doi);
                } else {
                    paper.put("url", workObj.getStr("id", ""));
                }

                // 发表类型 → 证据等级
                String type = workObj.getStr("type", "");
                paper.put("evidenceLevel", determineOpenAlexEvidenceLevel(type));
                paper.put("type", type);

                // 开放获取
                JSONObject openAccess = workObj.getJSONObject("open_access");
                if (openAccess != null) {
                    boolean isOa = openAccess.getBool("is_oa", false);
                    paper.put("isOpenAccess", isOa);
                    String oaUrl = openAccess.getStr("oa_url", "");
                    if (oaUrl != null && !oaUrl.isEmpty()) {
                        paper.put("pdfUrl", oaUrl);
                    }
                }

                // 来源期刊/会议
                JSONObject primaryLocation = workObj.getJSONObject("primary_location");
                if (primaryLocation != null) {
                    JSONObject source = primaryLocation.getJSONObject("source");
                    if (source != null) {
                        paper.put("venue", source.getStr("display_name", ""));
                    }
                }

                paper.put("source", "openalex");
                papers.add(paper);
            }
        } catch (Exception e) {
            log.warn("Failed to parse OpenAlex JSON: {}", e.getMessage());
        }
        return papers;
    }

    /**
     * 从 OpenAlex 的 inverted index 重建摘要文本
     * OpenAlex 出于版权原因，将摘要存储为 {word: [position1, position2, ...]} 格式
     */
    private String reconstructAbstract(JSONObject invertedIndex) {
        if (invertedIndex == null || invertedIndex.isEmpty()) {
            return "";
        }
        try {
            // 找到最大位置
            int maxPos = 0;
            for (String word : invertedIndex.keySet()) {
                JSONArray positions = invertedIndex.getJSONArray(word);
                if (positions != null) {
                    for (int i = 0; i < positions.size(); i++) {
                        int pos = positions.getInt(i);
                        if (pos > maxPos) maxPos = pos;
                    }
                }
            }
            // 填充词语
            String[] words = new String[maxPos + 1];
            for (String word : invertedIndex.keySet()) {
                JSONArray positions = invertedIndex.getJSONArray(word);
                if (positions != null) {
                    for (int i = 0; i < positions.size(); i++) {
                        int pos = positions.getInt(i);
                        words[pos] = word;
                    }
                }
            }
            // 拼接
            StringBuilder sb = new StringBuilder();
            for (String word : words) {
                if (word != null) {
                    if (sb.length() > 0) sb.append(" ");
                    sb.append(word);
                }
            }
            return sb.toString().trim();
        } catch (Exception e) {
            log.warn("Failed to reconstruct OpenAlex abstract: {}", e.getMessage());
            return "";
        }
    }

    /**
     * 根据 OpenAlex work type 判断证据等级
     */
    private String determineOpenAlexEvidenceLevel(String type) {
        if (type == null || type.isEmpty()) return "B";
        switch (type) {
            case "article":
                return "A";  // 期刊文章（同行评审）
            case "review":
                return "C";  // 综述
            case "book-chapter":
            case "book":
                return "A";  // 书籍章节/专著
            case "conference-paper":
                return "B";  // 会议论文
            case "preprint":
                return "B";  // 预印本
            case "dataset":
                return "D";  // 数据集
            default:
                return "B";
        }
    }

    // ==================== arXiv 搜索 ====================

    /**
     * arXiv API 搜索
     * 使用 Atom XML 格式返回，解析为结构化数据
     * 优化：标题式查询自动使用 ti: 前缀，提高精确匹配
     */
    private List<Map<String, Object>> searchArxiv(String query, Integer yearFrom, Integer yearTo, int max) {
        // 判断是否为标题式查询（5+ 个词、首字母大写、引号包裹等特征）
        String searchField = isTitleQuery(query) ? "ti:" : "all:";
        // arXiv 多取一些结果（max 的 2 倍），然后按年份过滤后截取
        int fetchSize = Math.min(max * 2, 40);

        StringBuilder urlBuilder = new StringBuilder(arxivBaseUrl);
        urlBuilder.append("?search_query=").append(searchField).append(URLEncoder.encode(query, StandardCharsets.UTF_8));
        urlBuilder.append("&start=0&max_results=").append(fetchSize);
        urlBuilder.append("&sortBy=relevance&sortOrder=descending");

        // arXiv 强制 HTTPS，Hutool 需手动启用重定向
        String response = HttpUtil.createGet(urlBuilder.toString())
                .setMaxRedirectCount(3)
                .timeout(arxivTimeout * 1000)
                .execute()
                .body();
        log.info("arXiv API response length: {}, searchField={}", response.length(), searchField);

        return parseArxivXml(response, yearFrom, yearTo, max);
    }

    /**
     * 判断查询是否为标题式查询
     */
    private boolean isTitleQuery(String query) {
        if (query == null || query.isEmpty()) return false;
        String trimmed = query.trim();
        if ((trimmed.startsWith("\"") && trimmed.endsWith("\"")) ||
            (trimmed.startsWith("'") && trimmed.endsWith("'"))) {
            return true;
        }
        String[] words = trimmed.split("\\s+");
        if (words.length >= 5) {
            String lower = trimmed.toLowerCase();
            return lower.contains(" the ") || lower.contains(" a ") || lower.contains(" of ")
                    || lower.contains(" for ") || lower.contains(" on ") || lower.contains(" is ")
                    || lower.contains(" and ") || lower.contains(" in ") || lower.contains(" to ");
        }
        return false;
    }

    /**
     * 解析 arXiv Atom XML 响应
     */
    private List<Map<String, Object>> parseArxivXml(String xml, Integer yearFrom, Integer yearTo, int maxResults) {
        List<Map<String, Object>> papers = new ArrayList<>();
        try {
            if (xml == null || xml.isEmpty() || !xml.contains("<entry>")) {
                log.warn("arXiv returned empty or invalid response");
                return papers;
            }
            String[] entries = xml.split("<entry>");
            for (int i = 1; i < entries.length; i++) {
                String entry = entries[i];
                Map<String, Object> paper = new HashMap<>();

                String title = extractXmlTag(entry, "title").replaceAll("\\s+", " ").trim();
                paper.put("title", title);

                String id = extractXmlTag(entry, "id");
                String arxivId = id.replaceAll(".*abs/", "").trim();
                if (arxivId.endsWith("/")) arxivId = arxivId.substring(0, arxivId.length() - 1);
                arxivId = arxivId.replaceAll("v\\d+$", "");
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
                if (papers.size() >= maxResults) break;
            }
        } catch (Exception e) {
            log.warn("Failed to parse arXiv XML: {}", e.getMessage());
        }
        return papers;
    }

    // ==================== PubMed 搜索 ====================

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

        String searchResponse = HttpUtil.createGet(searchUrl.toString())
                .setMaxRedirectCount(3)
                .timeout(pubmedTimeout * 1000)
                .execute()
                .body();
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

        String fetchResponse = HttpUtil.createGet(fetchUrl.toString())
                .setMaxRedirectCount(3)
                .timeout(pubmedTimeout * 1000)
                .execute()
                .body();
        return parsePubmedXml(fetchResponse);
    }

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

    private List<Map<String, Object>> parsePubmedXml(String xml) {
        List<Map<String, Object>> papers = new ArrayList<>();
        try {
            if (xml == null || xml.isEmpty() || !xml.contains("<PubmedArticle>")) {
                return papers;
            }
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

    // ==================== 搜索结果自动缓存 ====================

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

                if (knowledgeBase.existsByPaperId(paperId)) {
                    skipped++;
                    continue;
                }

                String title = (String) paper.getOrDefault("title", "");
                String abstractText = (String) paper.getOrDefault("abstract", "");

                if (abstractText == null || abstractText.isEmpty()) {
                    log.debug("Skipping paper {} (no abstract)", paperId);
                    continue;
                }

                Object authorsObj = paper.get("authors");
                String authors = formatAuthors(authorsObj);

                int year = 0;
                Object yearObj = paper.get("year");
                if (yearObj instanceof Number) {
                    year = ((Number) yearObj).intValue();
                }

                String source = (String) paper.getOrDefault("source", "unknown");
                String evidenceLevel = (String) paper.getOrDefault("evidenceLevel", "B");

                knowledgeBase.ingestAbstract(paperId, title, authors, year, source, evidenceLevel, abstractText);
                cached++;

                log.debug("Cached paper: id='{}', title='{}'", paperId, title);

            } catch (Exception e) {
                log.warn("Failed to cache paper {}: {}", paper.get("id"), e.getMessage());
            }
        }

        log.info("Search results cached: {} new, {} already existed", cached, skipped);
    }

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
     * 按标题去重
     * 优先保留有引用数/来自 OpenAlex 的版本
     */
    private List<Map<String, Object>> deduplicatePapers(List<Map<String, Object>> papers) {
        List<Map<String, Object>> result = new ArrayList<>();
        List<String> seenTitles = new ArrayList<>();

        for (Map<String, Object> paper : papers) {
            String title = (String) paper.getOrDefault("title", "");
            boolean isDuplicate = false;
            for (int idx = 0; idx < seenTitles.size(); idx++) {
                String seen = seenTitles.get(idx);
                String normalized1 = title.toLowerCase().replaceAll("\\s+", "");
                String normalized2 = seen.toLowerCase().replaceAll("\\s+", "");
                if (normalized1.equals(normalized2) || (normalized1.length() > 20 && normalized2.length() > 20
                        && normalized1.contains(normalized2.substring(0, 20)))) {
                    isDuplicate = true;
                    Map<String, Object> existingPaper = result.get(idx);
                    int existingCitation = existingPaper.get("citationCount") instanceof Number
                            ? ((Number) existingPaper.get("citationCount")).intValue() : -1;
                    int newCitation = paper.get("citationCount") instanceof Number
                            ? ((Number) paper.get("citationCount")).intValue() : -1;
                    // OpenAlex 来源的优先级高于 arXiv（因为 OpenAlex 带引用数和证据等级）
                    boolean existingFromOA = "openalex".equals(existingPaper.get("source"));
                    boolean newFromOA = "openalex".equals(paper.get("source"));

                    if (newCitation > existingCitation || (!existingFromOA && newFromOA)) {
                        result.set(idx, paper);
                        seenTitles.set(idx, title);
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
