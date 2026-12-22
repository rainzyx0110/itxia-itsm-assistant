package com.itxia.common;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class SettingsService {
    private final JdbcClient jdbc;

    public SettingsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean autoAssignEnabled() {
        return readBoolean("auto_assign_enabled", true);
    }

    public boolean kcsAutoDraftEnabled() {
        return readBoolean("kcs_auto_draft_enabled", true);
    }

    public Map<String, Boolean> all() {
        Map<String, Boolean> settings = new LinkedHashMap<>();
        settings.put("autoAssignEnabled", autoAssignEnabled());
        settings.put("kcsAutoDraftEnabled", kcsAutoDraftEnabled());
        return settings;
    }

    public void setAutoAssign(boolean enabled) {
        write("auto_assign_enabled", Boolean.toString(enabled));
    }

    public void setKcsAutoDraft(boolean enabled) {
        write("kcs_auto_draft_enabled", Boolean.toString(enabled));
    }

    private boolean readBoolean(String key, boolean fallback) {
        return jdbc.sql("SELECT setting_value FROM sys_setting WHERE setting_key = :key")
                .param("key", key).query(String.class).optional()
                .map(value -> Boolean.parseBoolean(value)).orElse(fallback);
    }

    private void write(String key, String value) {
        jdbc.sql("""
                INSERT INTO sys_setting (setting_key, setting_value) VALUES (:key, :value)
                ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value)
                """).param("key", key).param("value", value).update();
    }
}
