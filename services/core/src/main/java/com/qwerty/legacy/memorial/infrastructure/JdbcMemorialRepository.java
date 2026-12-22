package com.qwerty.legacy.memorial.infrastructure;

import com.qwerty.legacy.memorial.domain.DraftDetails;
import com.qwerty.legacy.memorial.domain.Memorial;
import com.qwerty.legacy.memorial.domain.MemorialRepository;
import com.qwerty.legacy.memorial.domain.SectionKind;
import com.qwerty.legacy.memorial.domain.Template;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcMemorialRepository implements MemorialRepository {
    private static final String COLUMNS = """
            id, owner_id, template_id, full_name, born_on, died_on, accent, font, layout, state, suspended_by_admin,
            preservation, visibility, tributes_enabled, tributes_moderated, package_id, slug, published_at,
            access_ends_at, archive_ends_at, visits, created_at, updated_at""";

    private final JdbcClient db;

    JdbcMemorialRepository(JdbcClient db) {
        this.db = db;
    }

    @Override
    public List<Template> activeTemplates() {
        return db.sql("select id, name, category, layout, accent, font, tier from templates where active order by tier, name")
        .query(Template.class).list();
    }

    @Override
    public boolean templateAvailable(UUID templateId, int maxTier) {
        return count("select count(*) from templates where id=? and active and tier<=?", templateId, maxTier) > 0;
    }

    @Override
    public int templateTier(UUID packageId) {
        return db.sql("select template_tier from packages where id=?").param(packageId).query(Integer.class).single();
    }

    @Override
    public Optional<Memorial> find(UUID id) {
        return db.sql("select " + COLUMNS + " from memorials where id=?").param(id).query(Memorial.class).optional();
    }

    @Override
    public Optional<Memorial> findBySlug(String slug) {
        return db.sql("select " + COLUMNS + " from memorials where slug=?").param(slug).query(Memorial.class).optional();
    }

    @Override
    public List<Memorial> visibleTo(UUID userId, String email) {
        return db.sql("select " + COLUMNS + """
         from memorials where owner_id=? or id in (select memorial_id from collaborators where email=lower(?))
        order by created_at desc""").params(userId, email).query(Memorial.class).list();
    }

    @Override
    public long countOwnedBy(UUID ownerId) {
        return count("select count(*) from memorials where owner_id=?", ownerId);
    }

    @Override
    public UUID insert(UUID ownerId, DraftDetails d) {
        return db.sql("""
        insert into memorials(owner_id, template_id, full_name, born_on, died_on, accent, font, layout)
        values (?,?,?,?,?,?,?,?) returning id""")
        .params(ownerId, d.templateId(), d.fullName(), d.bornOn(), d.diedOn(), d.accent(), d.font(), d.layout())
        .query(UUID.class).single();
    }

    @Override
    public void update(UUID id, DraftDetails d) {
        db.sql("""
        update memorials set template_id=?, full_name=?, born_on=?, died_on=?, accent=?, font=?, layout=?,
        updated_at=now() where id=?""")
        .params(d.templateId(), d.fullName(), d.bornOn(), d.diedOn(), d.accent(), d.font(), d.layout(), id).update();
    }

    @Override
    public Map<SectionKind, String> sections(UUID id) {
        Map<SectionKind, String> out = new LinkedHashMap<>();
        db.sql("select kind, content from sections where memorial_id=?").param(id)
        .query((rs, n) -> out.put(SectionKind.valueOf(rs.getString("kind")), rs.getString("content"))).list();
        return out;
    }

    @Override
    public void saveSection(UUID id, SectionKind kind, String content) {
        db.sql("""
        insert into sections(memorial_id, kind, content) values (?,?,?)
        on conflict (memorial_id, kind) do update set content = excluded.content""")
        .params(id, kind.name(), content).update();
    }

    @Override
    public void deleteSection(UUID id, SectionKind kind) {
        db.sql("delete from sections where memorial_id=? and kind=?").params(id, kind.name()).update();
    }

    @Override
    public void touch(UUID id) {
        db.sql("update memorials set updated_at=now() where id=?").param(id).update();
    }

    @Override
    public boolean isComplete(UUID id) {
        return count("""
        select count(*) from memorials m join sections s on s.memorial_id=m.id and s.kind='BIOGRAPHY'
        where m.id=? and m.died_on is not null""", id) == 1;
    }

    @Override
    public void markReady(UUID id) {
        db.sql("update memorials set state='READY', updated_at=now() where id=?").param(id).update();
    }

    @Override
    public void demoteToDraft(UUID id) {
        db.sql("update memorials set state='DRAFT' where id=? and state='READY'").param(id).update();
    }

    @Override
    public void setAccessCodeHash(UUID id, String hash) {
        db.sql("update memorials set access_code_hash=? where id=?").params(hash, id).update();
    }

    @Override
    public boolean hasAccessCode(UUID id) {
        return count("select count(*) from memorials where id=? and access_code_hash is not null", id) > 0;
    }

    @Override
    public void updateSettings(UUID id, String visibility, boolean tributesEnabled, boolean tributesModerated) {
        db.sql("update memorials set visibility=?, tributes_enabled=?, tributes_moderated=?, updated_at=now() where id=?")
        .params(visibility, tributesEnabled, tributesModerated, id).update();
    }

    @Override
    public boolean hasPayments(UUID id) {
        return count("select count(*) from payments where memorial_id=?", id) > 0;
    }

    @Override
    public void delete(UUID id) {
        db.sql("delete from memorials where id=?").param(id).update();
    }

    @Override
    public boolean isCollaborator(UUID id, String email) {
        return count("select count(*) from collaborators where memorial_id=? and email=lower(?)", id, email) > 0;
    }

    @Override
    public List<String> collaborators(UUID id) {
        return db.sql("select email from collaborators where memorial_id=? order by email").param(id).query(String.class).list();
    }

    @Override
    public void addCollaborator(UUID id, String email) {
        db.sql("insert into collaborators(memorial_id, email) values (?, lower(?)) on conflict do nothing").params(id, email).update();
    }

    @Override
    public void removeCollaborator(UUID id, String email) {
        db.sql("delete from collaborators where memorial_id=? and email=lower(?)").params(id, email).update();
    }

    private long count(String sql, Object... params) {
        return db.sql(sql).params(params).query(Long.class).single();
    }
}
