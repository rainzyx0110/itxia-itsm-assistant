package com.itxia.ticket;

import com.itxia.common.AuthUser;
import com.itxia.common.CurrentUser;
import com.itxia.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/tickets")
class TicketController {
    private final TicketService tickets;

    TicketController(TicketService tickets) {
        this.tickets = tickets;
    }

    @GetMapping
    Result<List<TicketService.TicketSummary>> list(@RequestParam(defaultValue = "") String status,
                                                    @RequestParam(defaultValue = "") String priority,
                                                    @RequestParam(defaultValue = "") String q,
                                                    @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(tickets.list(CurrentUser.from(jwt), status, priority, q));
    }

    @GetMapping("/{no}")
    Result<TicketService.TicketDetail> get(@PathVariable String no, @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(tickets.get(no, CurrentUser.from(jwt)));
    }

    @PostMapping
    Result<String> create(@Valid @RequestBody CreateRequest input, @AuthenticationPrincipal Jwt jwt) {
        AuthUser actor = CurrentUser.from(jwt);
        return Result.ok(tickets.create(actor, new TicketService.CreateInput(
                input.title(), input.description(), input.category(), input.priority(), input.assetId(),
                input.attachmentIds(), input.aiContextSummary(), "WEB")));
    }

    @PostMapping("/{no}/claim")
    Result<Void> claim(@PathVariable String no, @AuthenticationPrincipal Jwt jwt) {
        tickets.claim(no, CurrentUser.from(jwt));
        return Result.ok(null);
    }

    @PostMapping("/{no}/start")
    Result<Void> start(@PathVariable String no, @AuthenticationPrincipal Jwt jwt) {
        tickets.start(no, CurrentUser.from(jwt));
        return Result.ok(null);
    }

    @PostMapping("/{no}/waiting")
    Result<Void> waiting(@PathVariable String no, @Valid @RequestBody ContentRequest input,
                         @AuthenticationPrincipal Jwt jwt) {
        tickets.waiting(no, CurrentUser.from(jwt), input.content());
        return Result.ok(null);
    }

    @PostMapping("/{no}/reply")
    Result<Void> reply(@PathVariable String no, @Valid @RequestBody ContentRequest input,
                       @AuthenticationPrincipal Jwt jwt) {
        tickets.reply(no, CurrentUser.from(jwt), input.content());
        return Result.ok(null);
    }

    @PostMapping("/{no}/resume")
    Result<Void> resume(@PathVariable String no, @AuthenticationPrincipal Jwt jwt) {
        tickets.resume(no, CurrentUser.from(jwt));
        return Result.ok(null);
    }

    @PostMapping("/{no}/transfer")
    Result<Void> transfer(@PathVariable String no, @Valid @RequestBody TransferRequest input,
                          @AuthenticationPrincipal Jwt jwt) {
        tickets.transfer(no, CurrentUser.from(jwt), input.engineerId(), input.reason());
        return Result.ok(null);
    }

    @PostMapping("/{no}/assign")
    Result<Void> assign(@PathVariable String no, @Valid @RequestBody AssignRequest input,
                        @AuthenticationPrincipal Jwt jwt) {
        tickets.assign(no, input.engineerId(), CurrentUser.from(jwt));
        return Result.ok(null);
    }

    @PostMapping("/{no}/resolve")
    Result<Void> resolve(@PathVariable String no, @Valid @RequestBody ResolveRequest input,
                         @AuthenticationPrincipal Jwt jwt) {
        tickets.resolve(no, CurrentUser.from(jwt),
                new TicketService.ResolutionInput(input.rootCause(), input.steps(), input.kcs()));
        return Result.ok(null);
    }

    @PostMapping("/{no}/close")
    Result<Void> close(@PathVariable String no, @AuthenticationPrincipal Jwt jwt) {
        tickets.close(no, CurrentUser.from(jwt));
        return Result.ok(null);
    }

    @PostMapping("/{no}/reopen")
    Result<Void> reopen(@PathVariable String no, @Valid @RequestBody ContentRequest input,
                        @AuthenticationPrincipal Jwt jwt) {
        tickets.reopen(no, CurrentUser.from(jwt), input.content());
        return Result.ok(null);
    }

    @PostMapping("/{no}/review")
    Result<TicketService.ReviewView> review(@PathVariable String no, @Valid @RequestBody ReviewRequest input,
                                            @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(tickets.review(no, CurrentUser.from(jwt), new TicketService.ReviewInput(
                input.overallScore(), input.speedScore(), input.qualityScore(), input.tags(), input.comment())));
    }

    @PostMapping("/{no}/urge")
    Result<TicketService.UrgeResult> urge(@PathVariable String no, @AuthenticationPrincipal Jwt jwt) {
        return Result.ok(tickets.urge(no, CurrentUser.from(jwt)));
    }

    @PostMapping("/{no}/cancel")
    Result<Void> cancel(@PathVariable String no, @AuthenticationPrincipal Jwt jwt) {
        tickets.cancel(no, CurrentUser.from(jwt));
        return Result.ok(null);
    }

    record CreateRequest(@NotBlank @Size(max = 160) String title,
                         @NotBlank @Size(max = 4000) String description,
                         @Size(max = 40) String category, @Size(max = 2) String priority,
                         @Positive Long assetId, @Size(max = 5) List<@Positive Long> attachmentIds,
                         @Size(max = 8000) String aiContextSummary) {
    }

    record ContentRequest(@NotBlank @Size(max = 4000) String content) {
    }

    record TransferRequest(@Positive Long engineerId, @NotBlank @Size(max = 1000) String reason) {
    }

    record AssignRequest(@NotNull @Positive Long engineerId) {
    }

    record ResolveRequest(@Size(max = 4000) String rootCause, @NotBlank @Size(max = 4000) String steps,
                          Boolean kcs) {
    }

    record ReviewRequest(@NotNull @Min(1) @Max(5) Integer overallScore,
                         @NotNull @Min(1) @Max(5) Integer speedScore,
                         @NotNull @Min(1) @Max(5) Integer qualityScore,
                         @Size(max = 6) List<@Size(max = 40) String> tags,
                         @Size(max = 1000) String comment) {
    }
}
