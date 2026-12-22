package com.itxia.sla;

import com.itxia.common.AuthUser;
import com.itxia.common.CurrentUser;
import com.itxia.common.Result;
import com.itxia.ticket.TicketService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/dashboard")
class DashboardController {
    private final DashboardService dashboard;
    private final TicketService tickets;

    DashboardController(DashboardService dashboard, TicketService tickets) {
        this.dashboard = dashboard;
        this.tickets = tickets;
    }

    @GetMapping
    Result<DashboardService.Dashboard> load(@AuthenticationPrincipal Jwt jwt) {
        requireSupervisor(CurrentUser.from(jwt));
        return Result.ok(dashboard.load());
    }

    @GetMapping("/workload")
    Result<Workload> workload(@AuthenticationPrincipal Jwt jwt) {
        AuthUser actor = CurrentUser.from(jwt);
        requireSupervisor(actor);
        return Result.ok(new Workload(dashboard.engineers(),
                tickets.list(actor, "PENDING_ASSIGN", "", "")));
    }

    private static void requireSupervisor(AuthUser actor) {
        if (!actor.is("SUPERVISOR")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅运维主管可查看调度与时效大屏");
        }
    }

    record Workload(List<DashboardService.EngineerStat> engineers,
                    List<TicketService.TicketSummary> pendingTickets) {
    }
}
