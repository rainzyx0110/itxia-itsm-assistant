package com.itxia.kb;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class WikiRetrieval {
    private static final Logger LOG = LoggerFactory.getLogger(WikiRetrieval.class);
    private static final int RRF_K = 60;
    private static final int RESULT_LIMIT = 5;

    private final WikiSearch wiki;
    private final QdrantWikiIndex index;
    private final ObjectProvider<EmbeddingModel> embeddings;

    WikiRetrieval(WikiSearch wiki, ObjectProvider<QdrantWikiIndex> index, ObjectProvider<EmbeddingModel> embeddings) {
        this.wiki = wiki;
        this.index = index.getIfAvailable();
        this.embeddings = embeddings;
    }

    public List<WikiSearch.ArticleSummary> search(String query) {
        List<WikiSearch.ArticleSummary> lexical = wiki.search(query);
        if (query.isBlank() || index == null) {
            return lexical;
        }
        String exactCode = query.toUpperCase(Locale.ROOT);
        if (!lexical.isEmpty() && lexical.getFirst().articleCode().equals(exactCode)) {
            return lexical;
        }

        List<WikiSearch.ArticleSummary> semantic;
        try {
            semantic = index.search(embeddings.getObject().embed(query), 20).stream()
                    .filter(hit -> !hit.code().isBlank())
                    .flatMap(hit -> wiki.read(hit.code()).stream()
                            .filter(article -> article.currentVersion() == hit.version()))
                    .map(article -> new WikiSearch.ArticleSummary(article.articleCode(), article.title(),
                            article.category(), article.symptomSummary(), article.currentVersion()))
                    .distinct().limit(10).toList();
        } catch (RuntimeException failure) {
            LOG.warn("Wiki 向量检索暂不可用，使用 MySQL 检索；异常类型={}", failure.getClass().getSimpleName());
            return lexical;
        }
        Map<String, WikiSearch.ArticleSummary> results = new LinkedHashMap<>();
        Map<String, Double> scores = new LinkedHashMap<>();
        score(lexical, results, scores);
        score(semantic, results, scores);
        return results.values().stream()
                .sorted((left, right) -> Double.compare(scores.get(right.articleCode()), scores.get(left.articleCode())))
                .limit(RESULT_LIMIT).toList();
    }

    public Optional<WikiSearch.Article> read(String code) {
        return wiki.read(code);
    }

    private static void score(List<WikiSearch.ArticleSummary> ranked,
                              Map<String, WikiSearch.ArticleSummary> results, Map<String, Double> scores) {
        for (int i = 0; i < ranked.size(); i++) {
            WikiSearch.ArticleSummary article = ranked.get(i);
            results.putIfAbsent(article.articleCode(), article);
            scores.merge(article.articleCode(), 1.0 / (RRF_K + i + 1), Double::sum);
        }
    }
}
