package com.itxia.kb;

import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface WikiSearch {
    @Select("""
            SELECT article_code, title, category, symptom_summary, current_version
            FROM kb_article WHERE status = 'PUBLISHED' AND deleted = FALSE
              AND (#{query} = '' OR MATCH(title, symptom_summary, content_md) AGAINST (#{query} IN NATURAL LANGUAGE MODE)
                   OR LOCATE(#{query}, article_code) > 0 OR LOCATE(#{query}, title) > 0)
            ORDER BY (article_code = #{query}) DESC,
                     MATCH(title, symptom_summary, content_md) AGAINST (#{query} IN NATURAL LANGUAGE MODE) DESC,
                     article_code
            LIMIT 10
            """)
    List<ArticleSummary> search(String query);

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

    record IndexableArticle(long id, String articleCode, int currentVersion) {}

    record ArticleSummary(String articleCode, String title, String category, String symptomSummary, int currentVersion) {}
    record Article(String articleCode, String title, String category, String symptomSummary, int currentVersion,
                   String contentMd) {}
}
