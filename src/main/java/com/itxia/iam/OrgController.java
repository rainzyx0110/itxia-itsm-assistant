package com.itxia.iam;

import com.itxia.common.AuthUser;
import com.itxia.common.CurrentUser;
import com.itxia.common.Result;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class OrgController {
    private final JdbcClient jdbc;

    OrgController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/me")
    Result<Map<String, Object>> me(@AuthenticationPrincipal Jwt jwt) {
        AuthUser who = CurrentUser.from(jwt);
        Map<String, Object> row = jdbc.sql("""
                SELECT u.id, u.username, u.emp_no, u.real_name, u.role, u.dept_id, d.dept_name, u.work_status,
                       u.max_load, u.skill_tags_json
                FROM sys_user u JOIN sys_dept d ON d.id = u.dept_id WHERE u.id = :id
                """).param("id", who.id()).query().singleRow();
        return Result.ok(row);
    }

    @GetMapping("/departments")
    Result<List<Department>> departments() {
        return Result.ok(jdbc.sql("""
                SELECT id, parent_id, dept_code, dept_name FROM sys_dept WHERE deleted = FALSE ORDER BY id
                """).query(Department.class).list());
    }

    @GetMapping("/engineers")
    Result<List<EngineerOption>> engineers() {
        return Result.ok(jdbc.sql("""
                SELECT u.id, u.real_name, u.work_status, u.max_load, u.skill_tags_json,
                       (SELECT COUNT(*) FROM ticket_order t WHERE t.assignee_id = u.id AND t.deleted = FALSE
                           AND t.status IN ('ASSIGNED', 'IN_PROGRESS', 'WAITING_USER')) AS active_load
                FROM sys_user u WHERE u.role = 'ENGINEER' AND u.deleted = FALSE ORDER BY u.id
                """).query(EngineerOption.class).list());
    }

    @GetMapping("/users")
    Result<List<UserView>> users(@RequestParam(defaultValue = "") String role,
                                 @AuthenticationPrincipal Jwt jwt) {
        if (!CurrentUser.from(jwt).is("SUPERVISOR")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅运维主管可查看账号列表");
        }
        return Result.ok(jdbc.sql("""
                SELECT u.id, u.username, u.emp_no, u.real_name, u.role, u.dept_id, d.dept_name, u.work_status,
                       u.max_load, u.skill_tags_json,
                       (SELECT COUNT(*) FROM ticket_order t WHERE t.assignee_id = u.id AND t.deleted = FALSE
                           AND t.status IN ('ASSIGNED', 'IN_PROGRESS', 'WAITING_USER')) AS active_load
                FROM sys_user u JOIN sys_dept d ON d.id = u.dept_id
                WHERE u.deleted = FALSE AND (:role = '' OR u.role = :role)
                ORDER BY FIELD(u.role, 'SUPERVISOR', 'ENGINEER', 'EMPLOYEE'), u.id
                """).param("role", role.strip()).query(UserView.class).list());
    }

    record Department(long id, Long parentId, String deptCode, String deptName) {
    }

    record EngineerOption(long id, String realName, String workStatus, int maxLoad, String skillTagsJson,
                          long activeLoad) {
    }

    record UserView(long id, String username, String empNo, String realName, String role, long deptId,
                    String deptName, String workStatus, int maxLoad, String skillTagsJson, long activeLoad) {
    }
}
