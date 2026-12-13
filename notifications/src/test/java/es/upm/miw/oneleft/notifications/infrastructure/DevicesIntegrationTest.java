package es.upm.miw.oneleft.notifications.infrastructure;

import es.upm.miw.oneleft.notifications.TestcontainersConfiguration;
import es.upm.miw.oneleft.notifications.domain.port.in.ManagePushSubscriptionsUseCase;
import es.upm.miw.oneleft.notifications.domain.port.in.PersonalDataUseCase;
import es.upm.miw.oneleft.notifications.infrastructure.rest.NotificationController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * frontend#55 with a real PostgreSQL: the Android app registers and unregisters the FCM token of the device through the
 * API. What the test creates is removed at the end.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DevicesIntegrationTest {

    private static final String DEVICES = NotificationController.NOTIFICATIONS + "/push/devices";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PersonalDataUseCase personalData;

    private final UUID lucia = UUID.randomUUID();
    private final UUID diego = UUID.randomUUID();

    /** Erasing is repeatable, so it also cleans what the test left if it failed half way. */
    @AfterEach
    void clean() {
        personalData.erase(lucia);
        personalData.erase(diego);
    }

    private static RequestPostProcessor user(UUID id) {
        return jwt().jwt(token -> token.subject(id.toString()));
    }

    private String token(String name) {
        return name + "-" + lucia + ":APA91bExampleTokenForTheTestsOnly";
    }

    private void register(UUID userId, String token, String language) throws Exception {
        mockMvc.perform(put(DEVICES).with(user(userId)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"language\":\"%s\"}".formatted(token, language)))
                .andExpect(status().isNoContent());
    }

    private Long devicesOf(UUID userId) {
        return jdbc.queryForObject("SELECT count(*) FROM device_token WHERE user_id = ?", Long.class, userId);
    }

    @Test
    void theAppRegistersTheDeviceAndUnregistersIt() throws Exception {
        register(lucia, token("phone"), "en");
        register(lucia, token("phone"), "en");
        assertThat(devicesOf(lucia)).as("registering it again changes nothing").isEqualTo(1);

        mockMvc.perform(delete(DEVICES).with(user(diego)).param("token", token("phone")))
                .andExpect(status().isNoContent());
        assertThat(devicesOf(lucia)).as("someone else's token is left as it is").isEqualTo(1);
        mockMvc.perform(delete(DEVICES).with(user(lucia)).param("token", token("phone")))
                .andExpect(status().isNoContent());
        assertThat(devicesOf(lucia)).isZero();
    }

    @Test
    void theTokenMovesToWhoeverSignsInOnTheSamePhone() throws Exception {
        register(lucia, token("shared"), "es");

        register(diego, token("shared"), "en");

        assertThat(devicesOf(lucia)).isZero();
        assertThat(jdbc.queryForObject("SELECT language FROM device_token WHERE user_id = ?", String.class, diego))
                .isEqualTo("en");
    }

    @Test
    void eachPersonKeepsTheDevicesRegisteredMostRecently() throws Exception {
        for (var index = 0; index <= ManagePushSubscriptionsUseCase.MAX_DEVICES; index++) {
            register(lucia, token("phone" + index), "es");
        }

        assertThat(devicesOf(lucia)).isEqualTo(ManagePushSubscriptionsUseCase.MAX_DEVICES);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM device_token WHERE token = ?", Long.class,
                token("phone0"))).as("the oldest one is forgotten").isZero();
    }

    @Test
    void anInvalidTokenIsRejectedWithACode() throws Exception {
        mockMvc.perform(put(DEVICES).with(user(lucia)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"not a token\",\"language\":\"es\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("notifications.deviceToken"));
        assertThat(devicesOf(lucia)).isZero();
    }

    @Test
    void devicesNeedASession() throws Exception {
        mockMvc.perform(put(DEVICES).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\",\"language\":\"es\"}".formatted(token("phone"))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete(DEVICES).param("token", token("phone"))).andExpect(status().isUnauthorized());
    }
}
