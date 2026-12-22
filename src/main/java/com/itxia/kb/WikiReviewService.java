package com.itxia.kb;

import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class WikiReviewService {
    private static final Set<String> CATEGORIES = Set.of(
            "NETWORK", "SOFTWARE", "HARDWARE", "PRINT", "ACCOUNT", "SECURITY", "GENERAL");
    private final JdbcClient jdbc;

    WikiReviewService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Draft> pending() {
        return jdbc.sql("""
                SELECT a.article_code, a.title, a.category,
                       CASE WHEN a.current_version = 0 THEN TRUE ELSE FALSE END AS is_new,
                       v.version_no, CASE WHEN a.current_version = 0 THEN '' ELSE a.content_md END AS published_content,
                       v.content_md AS draft_content, v.ai_diff_summary, t.ticket_no AS source_ticket_no,
                       u.real_name AS submitter_name, v.created_at
                FROM kb_article_version v
                JOIN kb_article a ON a.id = v.article_id AND a.deleted = FALSE
                LEFT JOIN ticket_order t ON t.id = v.source_ticket_id
                LEFT JOIN sys_user u ON u.id = v.submitter_id
                WHERE v.review_status = 'PENDING' AND v.deleted = FALSE
                ORDER BY v.created_at, v.id LIMIT 100
                """).query(Draft.class).list();
    }

    List<AdminArticle> adminList() {
        return jdbc.sql("""
                SELECT a.id, a.article_code, a.title, a.category, a.status, a.current_version, a.source_type,
                       a.source_ticket_id, a.hit_count, a.resolved_count, a.updated_at,
                       (SELECT COUNT(*) FROM kb_article_version v WHERE v.article_id = a.id
                           AND v.review_status = 'PENDING' AND v.deleted = FALSE) AS pending_versions
                FROM kb_article a WHERE a.deleted = FALSE
                ORDER BY FIELD(a.status, 'PENDING_REVIEW', 'PUBLISHED', 'ARCHIVED'), a.article_code LIMIT 300
                """).query(AdminArticle.class).list();
    }

    Draft draft(String code, int version) {
        return jdbc.sql("""
                SELECT a.article_code, a.title, a.category,
                       CASE WHEN a.current_version = 0 THEN TRUE ELSE FALSE END AS is_new,
                       v.version_no, CASE WHEN a.current_version = 0 THEN '' ELSE a.content_md END AS published_content,
                       v.content_md AS draft_content, v.ai_diff_summary, t.ticket_no AS source_ticket_no,
                       u.real_name AS submitter_name, v.created_at
                FROM kb_article_version v
                JOIN kb_article a ON a.id = v.article_id AND a.deleted = FALSE
                LEFT JOIN ticket_order t ON t.id = v.source_ticket_id
                LEFT JOIN sys_user u ON u.id = v.submitter_id
                WHERE a.article_code = :code AND v.version_no = :version
                """).param("code", code).param("version", version).query(Draft.class).single();
    }

    @Transactional
    Draft submit(String code, String content, long submitter) {
        ArticleHead head = lock(code);
        if ("PENDING_REVIEW".equals(head.status()) || head.currentVersion() == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "新词条尚未发布，请直接审核该草稿");
        }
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
        return draft(code, version);
    }

    @Transactional
    Draft createArticle(NewArticle input, long submitter) {
        String title = required(input.title(), 160, "词条标题");
        String summary = required(input.symptomSummary(), 2000, "症状摘要");
        String content = required(input.contentMd(), 12000, "SOP 正文");
        String category = input.category() == null ? "GENERAL" : input.category().strip().toUpperCase();
        if (!CATEGORIES.contains(category)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "词条分类无效");
        }
        String code = input.articleCode() == null || input.articleCode().isBlank()
                ? nextCode(category) : input.articleCode().strip().toUpperCase();
        if (!code.matches("KB-[A-Z]{2,8}-\\d{3,4}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "词条编号格式应类似 KB-NET-006");
        }
        if (jdbc.sql("SELECT EXISTS(SELECT 1 FROM kb_article WHERE article_code = :code)")
                .param("code", code).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "词条编号已存在");
        }
        var key = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO kb_article (article_code, title, category, symptom_summary, content_md, device_models_json,
                                        related_codes_json, status, current_version, source_type)
                VALUES (:code, :title, :category, :summary, :content, JSON_ARRAY(), JSON_ARRAY(),
                        'PENDING_REVIEW', 0, 'MANUAL')
                """).param("code", code).param("title", title).param("category", category)
                .param("summary", summary).param("content", content).update(key, "id");
        jdbc.sql("""
                INSERT INTO kb_article_version (article_id, version_no, content_md, submitter_id, review_status)
                VALUES (:article, 1, :content, :submitter, 'PENDING')
                """).param("article", key.getKey().longValue()).param("content", content)
                .param("submitter", submitter).update();
        return draft(code, 1);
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
            jdbc.sql("""
                    UPDATE kb_article SET status = 'PUBLISHED', current_version = :version, content_md = :content
                    WHERE id = :id
                    """).param("id", head.id()).param("version", version).param("content", content).update();
        } else if (head.currentVersion() == 0) {
            jdbc.sql("UPDATE kb_article SET status = 'ARCHIVED' WHERE id = :id")
                    .param("id", head.id()).update();
        }
    }

    @Transactional
    void feedback(String code, boolean helpful) {
        int changed = jdbc.sql("""
                UPDATE kb_article SET hit_count = hit_count + 1,
                    resolved_count = resolved_count + :helpful
                WHERE article_code = :code AND status = 'PUBLISHED' AND deleted = FALSE
                """).param("helpful", helpful ? 1 : 0).param("code", code).update();
        if (changed != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到已发布词条");
        }
    }

    private ArticleHead lock(String code) {
        return jdbc.sql("""
                SELECT id, title, content_md, status, current_version FROM kb_article
                WHERE article_code = :code AND deleted = FALSE FOR UPDATE
                """).param("code", code).query(ArticleHead.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到词条"));
    }

    private String nextCode(String category) {
        String prefix = switch (category) {
            case "NETWORK" -> "NET";
            case "SOFTWARE" -> "SOFT";
            case "HARDWARE" -> "HW";
            case "PRINT" -> "PRINT";
            case "ACCOUNT" -> "ACCT";
            case "SECURITY" -> "SEC";
            default -> "GEN";
        };
        String base = "KB-" + prefix + "-";
        List<String> codes = jdbc.sql("""
                SELECT article_code FROM kb_article WHERE article_code LIKE :pattern
                """).param("pattern", base + "%").query(String.class).list();
        int max = codes.stream().map(code -> code.substring(base.length()))
                .filter(value -> value.matches("\\d{3,4}"))
                .mapToInt(Integer::parseInt).max().orElse(0);
        return base + String.format("%03d", max + 1);
    }

    private static String required(String value, int max, String name) {
        if (value == null || value.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + "不能为空");
        }
        String stripped = value.strip();
        if (stripped.length() > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + "内容过长");
        }
        return stripped;
    }

    record ArticleHead(long id, String title, String contentMd, String status, int currentVersion) {}
    record Draft(String articleCode, String title, String category, boolean isNew, int versionNo,
                 String publishedContent, String draftContent, String aiDiffSummary, String sourceTicketNo,
                 String submitterName, java.time.LocalDateTime createdAt) {}
    record AdminArticle(long id, String articleCode, String title, String category, String status,
                        int currentVersion, String sourceType, Long sourceTicketId, int hitCount,
                        int resolvedCount, java.time.LocalDateTime updatedAt, long pendingVersions) {}
    record NewArticle(String articleCode, String title, String category, String symptomSummary, String contentMd) {}
}
