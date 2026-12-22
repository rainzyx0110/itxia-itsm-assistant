package com.itxia.iam;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Configuration
@Profile("demo")
class DemoUsers {
    @Bean
    @Order(1)
    ApplicationRunner seedUsers(JdbcClient jdbc, BCryptPasswordEncoder passwords,
                                @Value("${itxia.demo-password}") String password,
                                @Value("${itxia.demo-admin-username:qianyu}") String adminUsername,
                                @Value("${itxia.demo-admin-password:123456}") String adminPassword) {
        return args -> {
            if (password.length() < 12 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
                throw new IllegalStateException("请设置 ITXIA_DEMO_PASSWORD，至少 12 字符且最多 72 字节");
            }
            String hash = passwords.encode(password);
            if (adminUsername.isBlank() || adminUsername.length() > 32 || adminPassword.isEmpty()
                    || adminPassword.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
                throw new IllegalStateException("请检查 ITXIA_DEMO_ADMIN_USERNAME / ITXIA_DEMO_ADMIN_PASSWORD");
            }
            insert(jdbc, adminUsername, "系统管理员", "SUPERVISOR", "IT", passwords.encode(adminPassword),
                    "ONLINE", 0, "[]");
            insert(jdbc, "employee", "林晓", "EMPLOYEE", "FIN", hash, "OFFLINE", 0, "[]");
            insert(jdbc, "employee2", "赵敏", "EMPLOYEE", "OPS", hash, "OFFLINE", 0, "[]");
            insert(jdbc, "engineer", "陈工", "ENGINEER", "IT", hash, "ONLINE", 5,
                    "[\"NETWORK\",\"SOFTWARE\",\"GENERAL\"]");
            insert(jdbc, "engineer2", "李工", "ENGINEER", "IT", hash, "ONLINE", 5,
                    "[\"HARDWARE\",\"PRINT\",\"GENERAL\"]");
            insert(jdbc, "engineer3", "周工", "ENGINEER", "IT", hash, "ONLINE", 4,
                    "[\"SOFTWARE\",\"ACCOUNT\",\"SECURITY\",\"NETWORK\"]");
            insert(jdbc, "supervisor", "王经理", "SUPERVISOR", "IT", hash, "ONLINE", 0, "[]");
            jdbc.sql("""
                    UPDATE asset_device a JOIN sys_user u ON u.username = 'employee'
                    SET a.owner_user_id = u.id
                    WHERE a.asset_no = 'IT-LP-DEMO-001' AND a.owner_user_id IS NULL
                        AND a.deleted = FALSE AND u.deleted = FALSE AND u.role = 'EMPLOYEE'
                    """).update();
        };
    }

    private void insert(JdbcClient jdbc, String name, String realName, String role, String dept, String hash,
                        String workStatus, int maxLoad, String skills) {
        jdbc.sql("""
                INSERT INTO sys_user
                    (emp_no, username, password_hash, real_name, role, dept_id, work_status, max_load, skill_tags_json)
                SELECT :name, :name, :hash, :realName, :role, id, :workStatus, :maxLoad, CAST(:skills AS JSON)
                FROM sys_dept WHERE dept_code = :dept
                ON DUPLICATE KEY UPDATE
                    real_name = VALUES(real_name), role = VALUES(role), dept_id = VALUES(dept_id),
                    work_status = VALUES(work_status), max_load = VALUES(max_load),
                    skill_tags_json = VALUES(skill_tags_json), deleted = FALSE
                """).param("name", name).param("hash", hash).param("realName", realName)
                .param("role", role).param("dept", dept).param("workStatus", workStatus)
                .param("maxLoad", maxLoad).param("skills", skills).update();
    }
}
