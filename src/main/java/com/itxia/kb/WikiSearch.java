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
            ORDER BY MATCH(title, symptom_summary, content_md) AGAINST (#{query} IN NATURAL LANGUAGE MODE) DESC,
                     article_code
            LIMIT 10
            """)
    List<ArticleSummary> search(String query);

    @Select("""
            SELECT article_code, title, category, symptom_summary, current_version, content_md
            FROM kb_article WHERE article_code = #{code} AND status = 'PUBLISHED' AND deleted = FALSE
            """)
    Optional<Article> read(String code);

    record ArticleSummary(String articleCode, String title, String category, String symptomSummary, int currentVersion) {}
    record Article(String articleCode, String title, String category, String symptomSummary, int currentVersion,
                   String contentMd) {}
}
