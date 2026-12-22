package com.itxia.kb;

import com.itxia.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/kb")
class WikiController {
    private final WikiRetrieval search;
    private final WikiReviewService review;
    private final JdbcClient jdbc;

    WikiController(WikiRetrieval search, WikiReviewService review, JdbcClient jdbc) {
        this.search = search;
        this.review = review;
        this.jdbc = jdbc;
    }

    @GetMapping("/articles")
    Result<List<WikiSearch.ArticleSummary>> search(@RequestParam(defaultValue = "") @Size(max = 200) String q,
                                                   @RequestParam(defaultValue = "") String category) {
        return Result.ok(search.search(q.strip(), category));
    }

    @GetMapping("/articles/{code}")
    Result<WikiSearch.Article> read(@PathVariable String code) {
        return Result.ok(search.read(code).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到已发布词条")));
    }

    @PostMapping("/articles/{code}/feedback")
    Result<Void> feedback(@PathVariable String code, @Valid @RequestBody FeedbackInput input) {
        review.feedback(code, input.helpful());
        return Result.ok(null);
    }

    @GetMapping("/admin/articles")
    Result<List<WikiReviewService.AdminArticle>> adminList() {
        return Result.ok(review.adminList());
    }

    @PostMapping("/articles")
    Result<WikiReviewService.Draft> create(@Valid @RequestBody NewArticleInput input,
                                           @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(review.createArticle(new WikiReviewService.NewArticle(input.articleCode(), input.title(),
                input.category(), input.symptomSummary(), input.contentMd()), Long.parseLong(jwt.getSubject())));
    }

    @GetMapping("/review")
    Result<List<WikiReviewService.Draft>> pending() {
        return Result.ok(review.pending());
    }

    @PostMapping("/review/{code}/drafts")
    Result<WikiReviewService.Draft> submit(@PathVariable String code, @Valid @RequestBody DraftInput input,
                                           @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(review.submit(code, input.contentMd().strip(), Long.parseLong(jwt.getSubject())));
    }

    @PostMapping("/review/{code}/drafts/{version}/decision")
    Result<Void> decide(@PathVariable String code, @PathVariable int version,
                        @Valid @RequestBody Decision input, @AuthenticationPrincipal Jwt jwt) {
        review.decide(code, version, Long.parseLong(jwt.getSubject()), input.publish(), input.comment());
        return Result.ok(null);
    }

    record DraftInput(@NotBlank @Size(max = 12000) String contentMd) {}
    record Decision(@NotNull Boolean publish, @Size(max = 500) String comment) {}
    record FeedbackInput(@NotNull Boolean helpful) {}
    record NewArticleInput(@Size(max = 40) String articleCode, @NotBlank @Size(max = 160) String title,
                           @NotBlank @Size(max = 40) String category,
                           @NotBlank @Size(max = 2000) String symptomSummary,
                           @NotBlank @Size(max = 12000) String contentMd) {}
}
