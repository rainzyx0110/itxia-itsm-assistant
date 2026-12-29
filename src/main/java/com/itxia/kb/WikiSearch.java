package com.itxia.kb;

import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface WikiSearch {
    @Select("""
            SELECT article_code, title, category, symptom_summary, current_version
            FROM kb_article WHERE status = 'PUBLISHED' AND deleted = FALSE
              AND (#{category} = '' OR category = #{category})
              AND (#{query} = '' OR MATCH(title, symptom_summary, content_md) AGAINST (#{query} IN NATURAL LANGUAGE MODE)
                   OR LOCATE(#{query}, article_code) > 0 OR LOCATE(#{query}, title) > 0
                   OR LOCATE(#{query}, symptom_summary) > 0)
            ORDER BY (article_code = #{query}) DESC,
                     MATCH(title, symptom_summary, content_md) AGAINST (#{query} IN NATURAL LANGUAGE MODE) DESC,
                     article_code
            LIMIT 50
            """)
    List<ArticleSummary> search(@Param("query") String query, @Param("category") String category);

    // code is a canonical, allowlisted token. Underscores are literal, not LIKE wildcards.
    @Select("""
            SELECT article_code, title, category, symptom_summary, current_version
            FROM kb_article WHERE status = 'PUBLISHED' AND deleted = FALSE
              AND (#{category} = '' OR category = #{category})
              AND REGEXP_LIKE(CONCAT_WS(' ', title, symptom_summary, content_md),
                              CONCAT('(^|[^A-Za-z0-9_])', #{code}, '([^A-Za-z0-9_]|$)'), 'i')
            ORDER BY (LOCATE(#{code}, title) > 0) DESC, (LOCATE(#{code}, symptom_summary) > 0) DESC, article_code
            LIMIT 5
            """)
    List<ArticleSummary> searchFaultCode(@Param("code") String code, @Param("category") String category);

    default List<ArticleSummary> search(String query) {
        return search(query, "");
    }

    @Select("""
            SELECT article_code, title, category, symptom_summary, current_version, content_md
            FROM kb_article WHERE article_code = #{code} AND status = 'PUBLISHED' AND deleted = FALSE
            """)
    Optional<Article> read(String code);

    @Select("""
            SELECT id, article_code, current_version FROM kb_article
            WHERE id > #{afterId} AND status = 'PUBLISHED' AND deleted = FALSE
            ORDER BY id LIMIT 50
            """)
    List<IndexableArticle> indexPage(long afterId);

    @Select("""
            SELECT id, article_code, current_version FROM kb_article
            WHERE id = #{articleId} AND status = 'PUBLISHED' AND deleted = FALSE FOR UPDATE
            """)
    Optional<IndexableArticle> lockForIndex(long articleId);

    @Select("""
            SELECT id, article_code, title, category, symptom_summary, current_version, content_md,
                   device_models_json, related_codes_json, source_ticket_id, hit_count, resolved_count
            FROM kb_article WHERE article_code = #{code} AND deleted = FALSE
            """)
    Optional<ArticleAdmin> adminRead(String code);

    record IndexableArticle(long id, String articleCode, int currentVersion) {}

    record ArticleSummary(String articleCode, String title, String category, String symptomSummary, int currentVersion) {}
    record Article(String articleCode, String title, String category, String symptomSummary, int currentVersion,
                   String contentMd) {}
    record ArticleAdmin(long id, String articleCode, String title, String category, String symptomSummary,
                        int currentVersion, String contentMd, String deviceModelsJson, String relatedCodesJson,
                        Long sourceTicketId, int hitCount, int resolvedCount) {}
}
