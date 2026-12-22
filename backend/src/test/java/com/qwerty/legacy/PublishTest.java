package com.qwerty.legacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class PublishTest extends Fixtures {

    String pay(String email, String memorialId, String code, String phone) throws Exception {
        UUID pkg = db.sql("select id from packages where code=?").param(code).query(UUID.class).single();
        String body = mvc.perform(post("/api/memorials/" + memorialId + "/payments").with(as(email))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"packageId\":\"" + pkg + "\",\"phone\":\"" + phone + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        String verified = mvc.perform(post("/api/payments/" + id + "/verify").with(as(email)))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(verified, "$.status");
    }

    String publish(String email, String id) throws Exception {
        assertThat(pay(email, id, "BASIC", "0712345678")).isEqualTo("SUCCEEDED");
        String body = mvc.perform(post("/api/memorials/" + id + "/publish").with(as(email)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.slug");
    }

    @Test
    void publishingNeedsASuccessfulPayment() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        mvc.perform(post("/api/memorials/" + id + "/publish").with(as(owner))).andExpect(status().isConflict());
        assertThat(pay(owner, id, "BASIC", "0712345000")).isEqualTo("FAILED");
        mvc.perform(post("/api/memorials/" + id + "/publish").with(as(owner))).andExpect(status().isConflict());
    }

    @Test
    void publicPageFollowsTheLifecycleAndKeepsItsAddress() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        upload(owner, id, png(30));
        String slug = publish(owner, id);

        mvc.perform(get("/m/" + slug)).andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("Jane Wanjiku")));
        mvc.perform(get("/api/memorials/" + id + "/qr").with(as(owner))).andExpect(content().contentType("image/png"));
        mvc.perform(post("/api/memorials/" + id + "/suspend").with(as(owner))).andExpect(status().isOk());
        mvc.perform(get("/m/" + slug)).andExpect(status().isNotFound());
        mvc.perform(post("/api/memorials/" + id + "/reactivate").with(as(owner)))
                .andExpect(jsonPath("$.slug").value(slug));
        db.sql("update memorials set access_ends_at = now() - interval '1 day' where id=?::uuid").param(id).update();
        mvc.perform(get("/m/" + slug)).andExpect(status().isNotFound());
    }

    @Test
    void restrictedPagesNeedTheCode() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        String mediaId = upload(owner, id, png(31));
        String slug = publish(owner, id);
        mvc.perform(put("/api/memorials/" + id + "/settings").with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"visibility\":\"RESTRICTED\",\"accessCode\":\"family2026\",\"tributesEnabled\":true,\"tributesModerated\":true}"))
                .andExpect(status().isOk());

        mvc.perform(get("/m/" + slug)).andExpect(content().string(Matchers.not(Matchers.containsString("Jane Wanjiku"))));
        mvc.perform(get("/m/" + slug + "/media/" + mediaId)).andExpect(status().isNotFound());
        var cookie = mvc.perform(post("/m/" + slug + "/unlock").param("code", "family2026"))
                .andReturn().getResponse().getCookie("view");
        mvc.perform(get("/m/" + slug).cookie(cookie))
                .andExpect(content().string(Matchers.containsString("Jane Wanjiku")));
    }
}
