package com.qwerty.legacy.audit;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Append-only record of significant actions (FR070). */
@Component
public class Audit {
    private final JdbcClient db;
    private final ObjectMapper json;

    public Audit(JdbcClient db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    public void log(UUID actor, String action, String type, Object objectId, String detail) {
        log(actor, action, type, objectId, detail, Map.of());
    }

    public void log(UUID actor, String action, String type, Object objectId, String detail, Map<String, ?> changes) {
        write(actor, action, type, objectId, detail, "SUCCESS", changes);
    }

    public void logFailure(UUID actor, String action, String type, Object objectId, String detail) {
        write(actor, action, type, objectId, detail, "FAILURE", Map.of());
    }

    private void write(UUID actor, String action, String type, Object objectId, String detail,
            String outcome, Map<String, ?> changes) {
        String changeJson;
        try {
            changeJson = json.writeValueAsString(changes);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Could not serialize audit changes", e);
        }
        RequestDetails request = requestDetails();
        db.sql("""
                insert into audit_events(
                  actor_id, actor_email, actor_role, action, object_type, object_id, detail, outcome,
                  source_ip, user_agent, request_method, request_path, request_id, changes)
                values (
                  ?, (select email from users where id=?), (select role from users where id=?),
                  ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, cast(? as jsonb))""")
                .params(actor, actor, actor, action, type, objectId == null ? null : objectId.toString(),
                        detail, outcome, request.sourceIp(), request.userAgent(), request.method(),
                        request.path(), request.requestId(), changeJson)
                .update();
    }

    private static RequestDetails requestDetails() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            return new RequestDetails(
                    limit(request.getRemoteAddr(), 64),
                    limit(request.getHeader("User-Agent"), 512),
                    limit(request.getMethod(), 16),
                    limit(request.getRequestURI(), 1024),
                    limit(request.getHeader("X-Request-ID"), 128));
        }
        return new RequestDetails(null, null, null, null, null);
    }

    private static String limit(String value, int length) {
        if (value == null || value.length() <= length) {
            return value;
        }
        return value.substring(0, length);
    }

    private record RequestDetails(String sourceIp, String userAgent, String method, String path, String requestId) {}
}
