package com.qwerty.legacy.media.api;

import com.qwerty.legacy.account.User;
import com.qwerty.legacy.media.application.MediaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/memorials/{memorialId}/media")
public class MediaController {
    private final MediaService service;

    MediaController(MediaService service) {
        this.service = service;
    }

    record Meta(@NotNull @Size(max = 300) String caption, @NotNull @Size(max = 80) String album,
            @NotNull Integer position, @NotNull Boolean cover, @Size(max = 2000) String description) {}

    @GetMapping
    MediaService.Gallery list(User user, @PathVariable UUID memorialId) {
        return service.gallery(user, memorialId);
    }

    @PostMapping
    Map<String, UUID> upload(User user, @PathVariable UUID memorialId, @RequestParam("file") MultipartFile file)
            throws IOException {
        return Map.of("id", service.upload(user, memorialId, file.getBytes()));
    }

    @GetMapping("/{id}/file")
    ResponseEntity<Resource> file(User user, @PathVariable UUID memorialId, @PathVariable UUID id) {
        return MediaResponses.of(service.openForEditor(user, memorialId, id));
    }

    @PutMapping("/{id}")
    void update(User user, @PathVariable UUID memorialId, @PathVariable UUID id, @Valid @RequestBody Meta meta) {
        service.update(user, memorialId, id, meta.caption(), meta.album(), meta.position(), meta.cover(), meta.description());
    }

    @DeleteMapping("/{id}")
    void delete(User user, @PathVariable UUID memorialId, @PathVariable UUID id) {
        service.delete(user, memorialId, id);
    }
}
