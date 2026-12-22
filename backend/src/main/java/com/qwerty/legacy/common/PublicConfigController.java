package com.qwerty.legacy.common;

import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public browser settings, so one web build works in every environment. */
@RestController
public class PublicConfigController {
    private final Environment env;

    public PublicConfigController(Environment env) {
        this.env = env;
    }

    @GetMapping("/api/public/config")
    Map<String, String> config() {
        return Map.of(
                "domain", env.getProperty("AUTH0_DOMAIN", ""),
                "clientId", env.getProperty("AUTH0_CLIENT_ID", ""),
                "audience", env.getProperty("AUTH0_AUDIENCE", "https://api.legacy.local"));
    }
}
