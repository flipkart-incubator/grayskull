package com.flipkart.grayskull.controllers;

import com.flipkart.grayskull.BaseIntegrationTest;
import com.flipkart.grayskull.models.dto.request.UpgradeSecretDataRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.web.util.UriUtils;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import static com.flipkart.grayskull.controllers.GrayskullUserRequestPostProcessor.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Secret names containing "/" (for example client ids like "authn-Prod-http://10.47.1.68:80-cl26") are accepted on
 * create, so they must also be usable on the path-based APIs when the name is sent URL-encoded ("%2F").
 */
class SecretNameWithSlashIntegrationTest extends BaseIntegrationTest {

    private static final String ADMIN_USER = "admin";
    private static final String PROJECT_ID = "project-slash-names";

    private static URI secretUri(String secretName, String suffix) {
        String encodedName = UriUtils.encodePathSegment(secretName, StandardCharsets.UTF_8);
        return URI.create("/v1/projects/" + PROJECT_ID + "/secrets/" + encodedName + suffix);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "authn-Prod-http://10.47.1.68:80-cl26",
            "team/db-password",
            "a//b///c"
    })
    void shouldReadMetadataAndValueWhenNameIsEncoded(String secretName) throws Exception {
        performCreateSecret(PROJECT_ID, secretName, "value-" + secretName, ADMIN_USER)
                .andExpect(status().isOk());

        mockMvc.perform(get(secretUri(secretName, "")).with(user(ADMIN_USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value(secretName));

        mockMvc.perform(get(secretUri(secretName, "/data")).with(user(ADMIN_USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.privatePart").value("value-" + secretName));
    }

    @Test
    void shouldUpgradeReadVersionAndDeleteWhenNameIsEncoded() throws Exception {
        String secretName = "authn-Prod-http://10.47.1.99:80-cl26";
        performCreateSecret(PROJECT_ID, secretName, "v1", ADMIN_USER).andExpect(status().isOk());

        UpgradeSecretDataRequest upgrade = new UpgradeSecretDataRequest();
        upgrade.setPublicPart("public-part");
        upgrade.setPrivatePart("v2");
        mockMvc.perform(post(secretUri(secretName, "/data"))
                        .with(user(ADMIN_USER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(upgrade)))
                .andExpect(status().isOk());

        mockMvc.perform(get(secretUri(secretName, "/data")).with(user(ADMIN_USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.privatePart").value("v2"));

        mockMvc.perform(get(secretUri(secretName, "/versions/1")).with(user(ADMIN_USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.privatePart").value("v1"));

        mockMvc.perform(delete(secretUri(secretName, "")).with(user(ADMIN_USER)))
                .andExpect(status().isOk());

        mockMvc.perform(get(secretUri(secretName, "")).with(user(ADMIN_USER)))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldNotTreatEncodedSlashAsPathSeparator() throws Exception {
        // A secret whose name ends in "/data" must not be confused with the /data endpoint of another secret.
        performCreateSecret(PROJECT_ID, "plain", "plain-value", ADMIN_USER).andExpect(status().isOk());
        performCreateSecret(PROJECT_ID, "plain/data", "other-value", ADMIN_USER).andExpect(status().isOk());

        mockMvc.perform(get(secretUri("plain/data", "")).with(user(ADMIN_USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("plain/data"));

        mockMvc.perform(get(secretUri("plain", "/data")).with(user(ADMIN_USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.privatePart").value("plain-value"));
    }

    @Test
    void shouldStillRejectRawDoubleSlash() throws Exception {
        performCreateSecret(PROJECT_ID, "authn-Prod-http://10.47.1.100:80-cl26", "value", ADMIN_USER)
                .andExpect(status().isOk());

        mockMvc.perform(get(URI.create("/v1/projects/" + PROJECT_ID + "/secrets/authn-Prod-http://10.47.1.100:80-cl26/data"))
                        .with(user(ADMIN_USER)))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"%2e%2e", "%2E%2E%2Fother", "..%2Fother", "a%5Cb", "a%3Bb", "a%00b"})
    void shouldStillRejectOtherBlockedSequences(String rawSegment) throws Exception {
        mockMvc.perform(get(URI.create("/v1/projects/" + PROJECT_ID + "/secrets/" + rawSegment + "/data"))
                        .with(user(ADMIN_USER)))
                .andExpect(status().isBadRequest());
    }
}
