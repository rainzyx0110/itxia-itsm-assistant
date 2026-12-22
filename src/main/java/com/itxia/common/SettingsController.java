package com.itxia.common;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/settings")
class SettingsController {
    private final SettingsService settings;

    SettingsController(SettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    Result<Map<String, Boolean>> get() {
        return Result.ok(settings.all());
    }

    @PutMapping("/auto-assign")
    Result<Map<String, Boolean>> autoAssign(@Valid @RequestBody Toggle input) {
        settings.setAutoAssign(input.enabled());
        return Result.ok(settings.all());
    }

    @PutMapping("/kcs-auto-draft")
    Result<Map<String, Boolean>> kcsAutoDraft(@Valid @RequestBody Toggle input) {
        settings.setKcsAutoDraft(input.enabled());
        return Result.ok(settings.all());
    }

    record Toggle(@NotNull Boolean enabled) {
    }
}
