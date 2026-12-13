package es.upm.miw.oneleft.notifications.domain.model;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeviceTokenTest {

    private static final String TOKEN = "dGVzdC1kZXZpY2U:APA91bExampleTokenForTheTestsOnly_0123-456789";

    @Test
    void aTokenOfFcmIsAcceptedAndTheLanguageIsSpanishUnlessItIsEnglish() {
        var userId = UUID.randomUUID();

        assertThat(new DeviceToken(userId, TOKEN, "en").language()).isEqualTo("en");
        assertThat(new DeviceToken(userId, TOKEN, "fr").language()).isEqualTo("es");
        assertThat(new DeviceToken(userId, TOKEN, null).language()).isEqualTo("es");
    }

    @Test
    void anythingElseIsRejectedWithACode() {
        for (var invalid : new String[]{null, "", "short:token", TOKEN + " ", TOKEN + "<script>", "x".repeat(1025)}) {
            assertThatThrownBy(() -> new DeviceToken(UUID.randomUUID(), invalid, "es")).as(String.valueOf(invalid))
                    .isInstanceOfSatisfying(ValidationException.class,
                            e -> assertThat(e.code()).isEqualTo("notifications.deviceToken"));
        }
    }
}
