package com.itxia.kb;

import com.itxia.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/kb")
class WikiController {
    private final WikiRetrieval search;
    private final WikiReviewService review;

    WikiController(WikiRetrieval search, WikiReviewService review) {
        this.search = search;
        this.review = review;
    }

    @GetMapping("/articles")
    Result<List<WikiSearch.ArticleSummary>> search(@RequestParam(defaultValue = "") @Size(max = 200) String q) {
        return Result.ok(search.search(q.strip()));
    }

    @GetMapping("/articles/{code}")
    Result<WikiSearch.Article> read(@PathVariable String code) {
        return Result.ok(search.read(code).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到已发布词条")));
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
}
