package com.qwerty.legacy.memorial.application;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.memorial.domain.Memorial;
import com.qwerty.legacy.memorial.domain.MemorialRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Object-level authorisation. Strangers get "not found" so ids reveal nothing. */
@Component
public class MemorialAccess {
    private final MemorialRepository memorials;

    public MemorialAccess(MemorialRepository memorials) {
        this.memorials = memorials;
    }

    public Memorial find(UUID id) {
        return memorials.find(id).orElseThrow(() -> ApiException.notFound("Memorial not found"));
    }

    public Optional<Memorial> findBySlug(String slug) {
        return memorials.findBySlug(slug);
    }

    /** Owner or invited contributor. */
    public Memorial editable(User user, UUID id) {
        Memorial m = find(id);
        if ("PURGED".equals(m.state())) {
            throw ApiException.notFound("Memorial content has been removed");
        }
        if (m.ownerId().equals(user.id())) {
            return m;
        }
        if (!memorials.isCollaborator(id, user.email())) {
            throw ApiException.notFound("Memorial not found");
        }
        return m;
    }

    public Memorial owned(User user, UUID id) {
        Memorial m = editable(user, id);
        if (!m.ownerId().equals(user.id())) {
            throw ApiException.forbidden("Only the memorial owner can do this");
        }
        return m;
    }
}
