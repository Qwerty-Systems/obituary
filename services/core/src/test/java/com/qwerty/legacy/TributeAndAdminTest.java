package com.qwerty.legacy;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class TributeAndAdminTest extends Fixtures {
    @Test
    void tributesWaitForTheFamilyAndAreEscaped() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        String slug = publish(owner, id);
        mvc.perform(post("/m/" + slug + "/tributes").sessionAttr("tribute_challenge:" + slug, 42)
                        .param("name", "Ali").param("message", "<b>Rest well</b>").param("challenge", "42"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/m/" + slug)).andExpect(content().string(Matchers.not(Matchers.containsString("Rest well"))));

        String list = mvc.perform(get("/api/memorials/" + id + "/tributes").with(as(owner)))
                .andReturn().getResponse().getContentAsString();
        String tribute = JsonPath.read(list, "$[0].id");
        mvc.perform(post("/api/memorials/" + id + "/tributes/" + tribute + "/approve").with(as(owner)))
                .andExpect(status().isOk());
        mvc.perform(get("/m/" + slug)).andExpect(content().string(Matchers.containsString("&lt;b&gt;Rest well")));
        mvc.perform(get("/api/memorials/" + id + "/export").with(as(owner)))
                .andExpect(content().contentType("application/zip"));
    }

    @Test
    void adminRulesAreEnforced() throws Exception {
        String owner = newEmail();
        String id = readyMemorial(owner);
        String slug = publish(owner, id);
        mvc.perform(get("/api/admin/stats").with(as(owner))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/stats").with(as("admin@example.com"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.published").isNumber());
        mvc.perform(post("/api/admin/memorials/" + UUID.fromString(id) + "/suspend").with(as("admin@example.com"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"test\"}")).andExpect(status().isOk());
        mvc.perform(get("/m/" + slug)).andExpect(status().isNotFound());
        mvc.perform(post("/api/memorials/" + id + "/reactivate").with(as(owner))).andExpect(status().isForbidden());
    }
}
