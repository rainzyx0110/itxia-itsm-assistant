package com.itxia.iam;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Configuration
@Profile("demo")
class DemoUsers {
    @Bean
    ApplicationRunner seedUsers(JdbcClient jdbc, BCryptPasswordEncoder passwords,
                                @Value("${itxia.demo-password}") String password) {
        return args -> {
            if (password.length() < 12 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
                throw new IllegalStateException("请设置 ITXIA_DEMO_PASSWORD，至少 12 字符且最多 72 字节");
            }
            String hash = passwords.encode(password);
            insert(jdbc, "employee", "林晓", "EMPLOYEE", "FIN", hash);
            insert(jdbc, "engineer", "陈工", "ENGINEER", "IT", hash);
            insert(jdbc, "supervisor", "王经理", "SUPERVISOR", "IT", hash);
            jdbc.sql("""
                    UPDATE asset_device a JOIN sys_user u ON u.username = 'employee'
                    SET a.owner_user_id = u.id
                    WHERE a.asset_no = 'IT-LP-DEMO-001' AND a.owner_user_id IS NULL
                        AND a.deleted = FALSE AND u.deleted = FALSE AND u.role = 'EMPLOYEE'
                    """).update();
        };
    }

    private void insert(JdbcClient jdbc, String name, String realName, String role, String dept, String hash) {
        jdbc.sql("""
                INSERT INTO sys_user (emp_no, username, password_hash, real_name, role, dept_id)
                SELECT :name, :name, :hash, :realName, :role, id FROM sys_dept WHERE dept_code = :dept
                ON DUPLICATE KEY UPDATE id = sys_user.id
                """).param("name", name).param("hash", hash).param("realName", realName)
                .param("role", role).param("dept", dept).update();
    }
}
