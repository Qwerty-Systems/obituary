package com.qwerty.legacy.memorial.domain;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface MemorialRepository {
    List<Template> activeTemplates();
    boolean templateAvailable(UUID templateId, int maxTier);
    int templateTier(UUID packageId);
    Optional<Memorial> find(UUID id);
    Optional<Memorial> findBySlug(String slug);
    List<Memorial> visibleTo(UUID userId, String email);
    long countOwnedBy(UUID ownerId);
    UUID insert(UUID ownerId, DraftDetails d);
    void update(UUID id, DraftDetails d);
    Map<SectionKind, String> sections(UUID id);
    void saveSection(UUID id, SectionKind kind, String content);
    void deleteSection(UUID id, SectionKind kind);
    void touch(UUID id);
    boolean isComplete(UUID id);
    void markReady(UUID id);
    void demoteToDraft(UUID id);
    void setAccessCodeHash(UUID id, String hash);
    boolean hasAccessCode(UUID id);
    void updateSettings(UUID id, String visibility, boolean tributesEnabled, boolean tributesModerated);
    boolean hasPayments(UUID id);
    void delete(UUID id);
    boolean isCollaborator(UUID id, String email);
    List<String> collaborators(UUID id);
    void addCollaborator(UUID id, String email);
    void removeCollaborator(UUID id, String email);
}
