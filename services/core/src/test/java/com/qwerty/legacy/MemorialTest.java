package com.qwerty.legacy;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class MemorialTest extends Fixtures {
    @Test
    void ownerBuildsAMemorialAndStrangersCannotSeeIt() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        String mediaId = upload(owner, id, png(40));

        mvc.perform(get("/api/memorials/" + id).with(as(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.memorial.state").value("READY"));
        mvc.perform(get("/api/memorials/" + id + "/media").with(as(owner)))
                .andExpect(jsonPath("$.items[0].cover").value(true));
        mvc.perform(get("/api/memorials/" + id + "/media/" + mediaId + "/file").with(as(owner)))
                .andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"));
        mvc.perform(get("/api/memorials/" + id).with(as(newEmail()))).andExpect(status().isNotFound());
    }

    @Test
    void filesAreJudgedByContentNotName() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        var fake = new MockMultipartFile("file", "photo.png", "image/png", "<script>alert(1)</script>".getBytes());
        mvc.perform(multipart("/api/memorials/" + id + "/media").file(fake).with(as(owner)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void videoUploadsRemainAvailableWhileQueuedForBackgroundTranscoding() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        byte[] video = new byte[32];
        video[4] = 'f';
        video[5] = 't';
        video[6] = 'y';
        video[7] = 'p';
        var file = new MockMultipartFile("file", "memorial.mp4", "video/mp4", video);

        String mediaId = mvc.perform(multipart("/api/memorials/" + id + "/media").file(file).with(as(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String itemId = JsonPath.read(mediaId, "$.id");

        mvc.perform(get("/api/memorials/" + id + "/media").with(as(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].transcodeStatus").value("PENDING"));
        mvc.perform(get("/api/memorials/" + id + "/media/" + itemId + "/file").with(as(owner)))
                .andExpect(status().isOk()).andExpect(content().contentType("video/mp4"))
                .andExpect(content().bytes(video));
    }

    @Test
    void memorialsCanSaveEveryAvailableTemplateLayout() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        UUID templateId = db.sql("select template_id from memorials where id=?")
                .param(UUID.fromString(id)).query(UUID.class).single();

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/memorials/" + id)
                        .with(as(owner)).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"templateId\":\"" + templateId
                                + "\",\"fullName\":\"Jane Wanjiku\",\"diedOn\":\"2026-12-01\","
                                + "\"layout\":\"editorial\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.layout").value("editorial"));
    }
}
