package com.qwerty.legacy;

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
}
