package com.foodstore.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.support.CatalogFixtures;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProductImageIT extends CatalogFixtures {

    private String productId;

    @BeforeEach
    void product() throws Exception {
        String cat = createCategory("Ghee", null).get("id").asText();
        productId = createProduct(completeProduct(cat, "Ghee"), null).get("id").asText();
    }

    static byte[] image(String format, int w, int h, boolean alpha) throws Exception {
        BufferedImage img = new BufferedImage(w, h, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(220, 160, 40, alpha ? 128 : 255));
        g.fillRect(0, 0, w, h);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    private MvcResult upload(byte[] content, String filename) throws Exception {
        return mvc.perform(multipart("/api/v1/admin/products/" + productId + "/images")
                        .file(new MockMultipartFile("file", filename, "image/jpeg", content))
                        .param("altText", "Jar of ghee")
                        .with(xsrf()).cookie(admin))
                .andReturn();
    }

    @Test
    void uploadResizesStripsAndServesTheImage() throws Exception {
        MvcResult r = upload(image("jpg", 3000, 2000, false), "photo.jpg");
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        JsonNode img = body(r);
        assertThat(img.get("width").asInt()).isEqualTo(1600);
        assertThat(img.get("height").asInt()).isEqualTo(1067);
        assertThat(img.get("url").asText()).startsWith("/media/products/" + productId + "/").endsWith(".jpg");
        assertThat(img.get("thumbUrl").asText()).endsWith("_thumb.jpg");

        byte[] served = mvc.perform(get(img.get("thumbUrl").asText())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        BufferedImage thumb = ImageIO.read(new ByteArrayInputStream(served));
        assertThat(Math.max(thumb.getWidth(), thumb.getHeight())).isEqualTo(400);

        mvc.perform(get("/api/v1/admin/products/" + productId).cookie(admin))
                .andExpect(jsonPath("$.images[0].altText").value("Jar of ghee"));
    }

    @Test
    void transparentPngStaysPng() throws Exception {
        JsonNode img = body(upload(image("png", 800, 800, true), "logo.png"));
        assertThat(img.get("url").asText()).endsWith(".png");
    }

    @Test
    void nonImagesAndTinyImagesAreRejected() throws Exception {
        MvcResult fake = upload("<?php echo 'hi'; ?>".getBytes(), "evil.jpg");
        assertThat(fake.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(fake).get("code").asText()).isEqualTo("UNSUPPORTED_IMAGE");

        MvcResult tiny = upload(image("png", 50, 50, false), "tiny.png");
        assertThat(tiny.getResponse().getStatus()).isEqualTo(400);

        byte[] truncated = java.util.Arrays.copyOf(image("jpg", 600, 600, false), 200);
        assertThat(upload(truncated, "broken.jpg").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void reorderAndDelete() throws Exception {
        String first = body(upload(image("jpg", 600, 600, false), "1.jpg")).get("id").asText();
        String second = body(upload(image("jpg", 600, 600, false), "2.jpg")).get("id").asText();

        mvc.perform(put("/api/v1/admin/products/" + productId + "/images/order").with(xsrf()).cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("imageIds", List.of(second, first)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(second));
        mvc.perform(put("/api/v1/admin/products/" + productId + "/images/order").with(xsrf()).cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("imageIds", List.of(second)))))
                .andExpect(status().isBadRequest());

        mvc.perform(delete("/api/v1/admin/images/" + second).with(xsrf()).cookie(admin))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/admin/products/" + productId).cookie(admin))
                .andExpect(jsonPath("$.images.length()").value(1))
                .andExpect(jsonPath("$.images[0].sortOrder").value(0));
    }

    @Test
    void mediaPathsCannotEscapeStorage() throws Exception {
        mvc.perform(get("/media/../application.yml")).andExpect(status().is4xxClientError());
        mvc.perform(get("/media/%2e%2e/%2e%2e/etc/passwd")).andExpect(status().is4xxClientError());
    }
}
