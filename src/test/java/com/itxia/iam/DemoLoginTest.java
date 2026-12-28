package com.itxia.iam;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

class DemoLoginTest {
    @Test
    void requiresDemoProfileAndExplicitSwitch() {
        assertEquals(0, registrations("demo", "false"));
        assertEquals(0, registrations("prod", "true"));
        assertEquals(1, registrations("demo", "true"));
    }

    private int registrations(String profile, String enabled) {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles(profile);
            context.getEnvironment().getPropertySources().addFirst(
                    new MapPropertySource("settings", Map.of("itxia.demo-login-enabled", enabled)));
            context.registerBean(DemoLoginController.class, definition -> definition.setLazyInit(true));
            context.refresh();
            return context.getBeanNamesForType(DemoLoginController.class).length;
        }
    }
}
