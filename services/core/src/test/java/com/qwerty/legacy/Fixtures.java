package com.qwerty.legacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

abstract class Fixtures extends ApiTest {
    static byte[] png(int width) throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, 20, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    /** A signed-up owner with a memorial that is ready for publication. */
    String readyMemorial(String email) throws Exception {
        mvc.perform(post("/api/me/accept-terms").with(as(email))).andExpect(status().isOk());
        UUID template = db.sql("select id from templates where tier=1 order by name limit 1").query(UUID.class).single();
        String created = mvc.perform(post("/api/memorials").with(as(email)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"templateId\":\"" + template + "\",\"fullName\":\"Jane Wanjiku\",\"diedOn\":\"2026-12-01\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");
        mvc.perform(put("/api/memorials/" + id + "/sections/BIOGRAPHY").with(as(email))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"A life well lived.\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/memorials/" + id + "/ready").with(as(email))).andExpect(status().isOk());
        return id;
    }

    String upload(String email, String memorialId, byte[] data) throws Exception {
        var file = new MockMultipartFile("file", "photo.png", "image/png", data);
        String body = mvc.perform(multipart("/api/memorials/" + memorialId + "/media").file(file).with(as(email)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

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
}
