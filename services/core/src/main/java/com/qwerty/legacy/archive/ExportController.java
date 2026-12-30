package com.qwerty.legacy.archive;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.common.ApiException;
import com.qwerty.legacy.audit.Audit;
import com.qwerty.legacy.storage.Storage;
import com.qwerty.legacy.memorial.domain.Memorial;
import com.qwerty.legacy.memorial.application.MemorialAccess;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/** The family's own copy of everything (FR051). */
@RestController
public class ExportController {
    private final JdbcClient db;
    private final MemorialAccess access;
    private final Storage storage;
    private final ObjectMapper json;
    private final Audit audit;

    public ExportController(JdbcClient db, MemorialAccess access, Storage storage, ObjectMapper json, Audit audit) {
        this.db = db;
        this.access = access;
        this.storage = storage;
        this.json = json;
        this.audit = audit;
    }

    record File(UUID id, String storageKey, String caption, String kind, long sizeBytes) {}
    record PackageLimits(int maxPhotos, int maxVideos, int storageMb) {}

    @GetMapping("/api/memorials/{id}/export")
    void export(User user, @PathVariable UUID id, @RequestParam(required = false) List<UUID> mediaIds,
            HttpServletResponse response) throws IOException {
        Memorial m = access.owned(user, id);
        PackageLimits limits = db.sql("""
                select p.max_photos,p.max_videos,p.storage_mb from memorials m
                join packages p on p.id=m.package_id where m.id=?""").param(id).query(PackageLimits.class).optional()
                .orElseThrow(() -> ApiException.conflict("A package is required before exporting memorial content"));
        var selectedIds = mediaIds == null ? List.<UUID>of() : mediaIds.stream().distinct().toList();
        List<File> files;
        if (selectedIds.isEmpty()) {
            files = db.sql("""
                    select id,storage_key,caption,kind,size_bytes from media
                    where memorial_id=? order by position""").param(id).query(File.class).list();
        } else {
            files = db.sql("""
                    select id,storage_key,caption,kind,size_bytes from media
                    where memorial_id=:id and id in (:ids) order by position""")
                    .param("id", id).param("ids", selectedIds).query(File.class).list();
        }
        if (!selectedIds.isEmpty() && files.size() != selectedIds.size()) {
            throw ApiException.notFound("One or more selected files do not belong to this memorial");
        }
        long photos = files.stream().filter(f -> "PHOTO".equals(f.kind())).count();
        long videos = files.size() - photos;
        long bytes = files.stream().mapToLong(File::sizeBytes).sum();
        if (photos > limits.maxPhotos() || videos > limits.maxVideos() || bytes > (long) limits.storageMb() * 1024 * 1024) {
            throw ApiException.conflict("Selected files exceed this package's export limits");
        }
        var content = new LinkedHashMap<String, Object>();
        content.put("memorial", m);
        content.put("sections", db.sql("select kind, content from sections where memorial_id=?").param(id).query().listOfRows());
        content.put("tributes", db.sql("select name, message from tributes where memorial_id=? and status='APPROVED'")
                .param(id).query().listOfRows());
        content.put("media", files.stream().map(f -> java.util.Map.of(
                "id", f.id(), "caption", f.caption(), "kind", f.kind(), "sizeBytes", f.sizeBytes())).toList());
        audit.log(user.id(), "EXPORT", "MEMORIAL", id, null);
        response.setContentType("application/zip");
        response.setHeader("Content-Disposition", "attachment; filename=\"memorial.zip\"");
        try (var zip = new ZipOutputStream(response.getOutputStream())) {
            zip.putNextEntry(new ZipEntry("memorial.json"));
            zip.write(json.writeValueAsBytes(content));
            for (File f : files) {
                zip.putNextEntry(new ZipEntry("media/" + f.storageKey().substring(f.storageKey().indexOf('/') + 1)));
                try (InputStream in = storage.load(f.storageKey()).getInputStream()) {
                    in.transferTo(zip);
                }
            }
        }
    }
}
