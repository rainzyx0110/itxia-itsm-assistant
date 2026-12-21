package com.itxia.kb;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class WikiReviewService {
    private final JdbcClient jdbc;

    WikiReviewService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Draft> pending() {
        return jdbc.sql("""
                SELECT a.article_code, a.title, v.version_no, a.content_md AS published_content,
                       v.content_md AS draft_content
                FROM kb_article_version v JOIN kb_article a ON a.id = v.article_id
                WHERE v.review_status = 'PENDING' AND v.deleted = FALSE AND a.deleted = FALSE
                ORDER BY v.created_at, v.id LIMIT 100
                """).query(Draft.class).list();
    }

    @Transactional
    Draft submit(String code, String content, long submitter) {
        ArticleHead head = lock(code);
        if (jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM kb_article_version
                    WHERE article_id = :id AND review_status = 'PENDING' AND deleted = FALSE)
                """).param("id", head.id()).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "词条已有待审核版本");
        }
        if (content.equals(head.contentMd())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "草稿内容未发生变化");
        }
        int version = jdbc.sql("""
                SELECT COALESCE(MAX(version_no), 0) + 1 FROM kb_article_version WHERE article_id = :id
                """).param("id", head.id()).query(Integer.class).single();
        jdbc.sql("""
                INSERT INTO kb_article_version (article_id, version_no, content_md, submitter_id, review_status)
                VALUES (:id, :version, :content, :submitter, 'PENDING')
                """).param("id", head.id()).param("version", version).param("content", content)
                .param("submitter", submitter).update();
        return new Draft(code, head.title(), version, head.contentMd(), content);
    }

    @Transactional
    void decide(String code, int version, long reviewer, boolean publish, String comment) {
        ArticleHead head = lock(code);
        String content = jdbc.sql("""
                SELECT content_md FROM kb_article_version WHERE article_id = :id AND version_no = :version
                AND review_status = 'PENDING' AND deleted = FALSE
                """).param("id", head.id()).param("version", version).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "该版本已处理或不存在"));
        jdbc.sql("""
                UPDATE kb_article_version SET review_status = :status, reviewer_id = :reviewer,
                    review_comment = :comment, reviewed_at = CURRENT_TIMESTAMP(6)
                WHERE article_id = :id AND version_no = :version
                """).param("status", publish ? "PUBLISHED" : "REJECTED").param("reviewer", reviewer)
                .param("comment", comment).param("id", head.id()).param("version", version).update();
        if (publish) {
            jdbc.sql("UPDATE kb_article SET current_version = :version, content_md = :content WHERE id = :id")
                    .param("id", head.id()).param("version", version).param("content", content).update();
        }
    }

    private ArticleHead lock(String code) {
        return jdbc.sql("""
                SELECT id, title, content_md FROM kb_article WHERE article_code = :code
                AND status = 'PUBLISHED' AND deleted = FALSE FOR UPDATE
                """).param("code", code).query(ArticleHead.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到已发布词条"));
    }

    record ArticleHead(long id, String title, String contentMd) {}
    record Draft(String articleCode, String title, int versionNo, String publishedContent, String draftContent) {}
}
