package com.itxia.kb;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
@Profile("vector")
@EnableScheduling
class WikiVectorSync {
    private static final Logger LOG = LoggerFactory.getLogger(WikiVectorSync.class);

    private final WikiSearch wiki;
    private final QdrantWikiIndex index;
    private final EmbeddingModel embeddings;
    private final TransactionTemplate transactions;

    WikiVectorSync(WikiSearch wiki, QdrantWikiIndex index, EmbeddingModel embeddings,
                   TransactionTemplate transactions) {
        this.wiki = wiki;
        this.index = index;
        this.embeddings = embeddings;
        this.transactions = transactions;
    }

    @Scheduled(fixedDelayString = "${itxia.wiki-vector.poll-millis}")
    void reconcile() {
        try {
            index.ensureCollection();
            long cursor = 0;
            while (true) {
                var articles = wiki.indexPage(cursor);
                if (articles.isEmpty()) {
                    return;
                }
                var versions = index.versions(articles.stream().map(WikiSearch.IndexableArticle::id).toList());
                for (var article : articles) {
                    var expected = new QdrantWikiIndex.IndexedVersion(article.articleCode(), article.currentVersion());
                    if (!expected.equals(versions.get(article.id()))) {
                        indexArticle(article);
                    }
                }
                cursor = articles.getLast().id();
            }
        } catch (RuntimeException failure) {
            String detail = failure instanceof IllegalStateException ? failure.getMessage()
                    : failure.getClass().getSimpleName();
            LOG.warn("Wiki 向量同步暂不可用，下轮重试；原因={}", detail);
        }
    }

    private void indexArticle(WikiSearch.IndexableArticle expected) {
        wiki.read(expected.articleCode()).filter(article -> article.currentVersion() == expected.currentVersion())
                .ifPresent(article -> {
                    String content = article.contentMd();
                    String text = article.title() + "\n" + article.symptomSummary() + "\n"
                            + content.substring(0, content.offsetByCodePoints(0,
                                    Math.min(4000, content.codePointCount(0, content.length()))));
                    float[] vector = embeddings.embed(text);
                    transactions.executeWithoutResult(status -> {
                        // Publishing and indexing use the same article lock. Exclude embeddings from the lock window.
                        if (wiki.lockForIndex(expected.id()).filter(expected::equals).isPresent()) {
                            index.upsert(expected, vector);
                            LOG.info("Wiki 向量已同步，词条={}，版本={}", expected.articleCode(), expected.currentVersion());
                        }
                    });
                });
    }
}
