package com.qwerty.legacy.memorial.application;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.common.Secrets;
import com.qwerty.legacy.memorial.domain.DraftDetails;
import com.qwerty.legacy.memorial.domain.Memorial;
import com.qwerty.legacy.memorial.domain.MemorialDeleting;
import com.qwerty.legacy.memorial.domain.MemorialRepository;
import com.qwerty.legacy.memorial.domain.SectionKind;
import com.qwerty.legacy.memorial.domain.Template;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemorialService {
    private static final int MAX_MEMORIALS = 20;
    private final MemorialRepository memorials;
    private final MemorialAccess access;
    private final Audit audit;
    private final Secrets secrets;
    private final ApplicationEventPublisher events;

    MemorialService(MemorialRepository memorials, MemorialAccess access, Audit audit, Secrets secrets,
            ApplicationEventPublisher events) {
        this.memorials = memorials;
        this.access = access;
        this.audit = audit;
        this.secrets = secrets;
        this.events = events;
    }

    public record Detail(Memorial memorial, boolean owner, Map<SectionKind, String> sections,
            List<String> collaborators) {}

    public List<Template> templates() {
        return memorials.activeTemplates();
    }

    public List<Memorial> mine(User user) {
        return memorials.visibleTo(user.id(), user.email());
    }

    public Memorial create(User user, DraftDetails d) {
        user.requireTerms();
        checkDates(d);
        checkTemplate(d.templateId(), 3);
        if (memorials.countOwnedBy(user.id()) >= MAX_MEMORIALS) {
            throw ApiException.conflict("You have reached the memorial limit for one account");
        }
        UUID id = memorials.insert(user.id(), d);
        audit.log(user.id(), "MEMORIAL_CREATE", "MEMORIAL", id, null);
        return access.find(id);
    }

    public Detail detail(User user, UUID id) {
        Memorial m = access.editable(user, id);
        return new Detail(m, m.ownerId().equals(user.id()), memorials.sections(id), memorials.collaborators(id));
    }

    @Transactional
    public Memorial update(User user, UUID id, DraftDetails d) {
        Memorial m = access.editable(user, id);
        checkDates(d);
        if (!d.templateId().equals(m.templateId())) {
            checkTemplate(d.templateId(), m.publishedAt() == null ? 3 : memorials.templateTier(m.packageId()));
        }
        if (m.publishedAt() != null && d.diedOn() == null) {
            throw ApiException.badRequest("A published memorial needs a date of death");
        }
        memorials.update(id, d);
        demoteIfIncomplete(id);
        audit.log(user.id(), "MEMORIAL_UPDATE", "MEMORIAL", id, null);
        return access.find(id);
    }

    @Transactional
    public void section(User user, UUID id, String kind, String content) {
        Memorial m = access.editable(user, id);
        SectionKind section;
        try {
            section = SectionKind.valueOf(kind);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Unknown section");
        }
        if (content.isBlank()) {
            if (m.publishedAt() != null && section == SectionKind.BIOGRAPHY) {
                throw ApiException.badRequest("A published memorial needs a biography");
            }
            memorials.deleteSection(id, section);
        } else {
            memorials.saveSection(id, section, content);
        }
        memorials.touch(id);
        demoteIfIncomplete(id);
        audit.log(user.id(), "SECTION_UPDATE", "MEMORIAL", id, kind);
    }

    public void settings(User user, UUID id, String visibility, String accessCode, boolean tributesEnabled,
            boolean tributesModerated) {
        access.owned(user, id);
        if (accessCode != null) {
            memorials.setAccessCodeHash(id, secrets.sign("code:" + id + ":" + accessCode));
        }
        if ("RESTRICTED".equals(visibility) && !memorials.hasAccessCode(id)) {
            throw ApiException.badRequest("Restricted memorials need an access code of 6 or more characters");
        }
        memorials.updateSettings(id, visibility, tributesEnabled, tributesModerated);
        audit.log(user.id(), "SETTINGS_UPDATE", "MEMORIAL", id, visibility);
    }

    @Transactional
    public Memorial ready(User user, UUID id) {
        Memorial m = access.owned(user, id);
        if (!"DRAFT".equals(m.state()) && !"READY".equals(m.state())) {
            throw ApiException.conflict("This memorial is already past the draft stage");
        }
        if (!memorials.isComplete(id)) {
            throw ApiException.badRequest("Add the date of death and a biography first");
        }
        memorials.markReady(id);
        return access.find(id);
    }

    @Transactional
    public void delete(User user, UUID id) {
        Memorial m = access.owned(user, id);
        if (m.publishedAt() != null || memorials.hasPayments(id)) {
            throw ApiException.conflict("Only drafts with no payment history can be deleted");
        }
        events.publishEvent(new MemorialDeleting(id));
        memorials.delete(id);
        audit.log(user.id(), "MEMORIAL_DELETE", "MEMORIAL", id, null);
    }

    public void invite(User user, UUID id, String email) {
        access.owned(user, id);
        memorials.addCollaborator(id, email);
        audit.log(user.id(), "COLLABORATOR_ADD", "MEMORIAL", id, email);
    }

    public void uninvite(User user, UUID id, String email) {
        access.owned(user, id);
        memorials.removeCollaborator(id, email);
        audit.log(user.id(), "COLLABORATOR_REMOVE", "MEMORIAL", id, email);
    }

    private void demoteIfIncomplete(UUID id) {
        if (!memorials.isComplete(id)) {
            memorials.demoteToDraft(id);
        }
    }

    private void checkTemplate(UUID templateId, int maxTier) {
        if (!memorials.templateAvailable(templateId, maxTier)) {
            throw ApiException.badRequest("That template is not available for this memorial");
        }
    }

    private static void checkDates(DraftDetails d) {
        if (!d.datesInOrder()) {
            throw ApiException.badRequest("Date of death cannot be before date of birth");
        }
    }
}
