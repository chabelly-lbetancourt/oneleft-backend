package es.upm.miw.oneleft.notifications.infrastructure.fcm;

import com.google.firebase.FirebaseApp;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** frontend#55: FCM is on only with a service account, and a wrong one is noticed when the service starts. */
class FcmConfigTest {

    @TempDir
    Path folder;

    @AfterEach
    void deleteTheFirebaseApp() {
        FirebaseApp.getApps().stream().filter(app -> app.getName().equals(FcmConfig.APP_NAME))
                .forEach(FirebaseApp::delete);
    }

    @Test
    void withoutCredentialsFcmIsOffAndTheServiceStarts() {
        var config = new FcmConfig();

        assertThat(config.devicePushSender(new FcmProperties(""), Clock.systemUTC()).enabled()).isFalse();
        assertThat(config.devicePushSender(new FcmProperties(null), Clock.systemUTC()).enabled()).isFalse();
    }

    @Test
    void aFileThatCannotBeReadStopsTheServiceNamingOnlyItsPath() {
        var missing = folder.resolve("missing.json").toString();

        assertThatThrownBy(() -> FcmConfig.client(new FcmProperties(missing)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(missing);
    }

    @Test
    void withAServiceAccountFcmIsOnWithoutCallingGoogle() throws Exception {
        var file = folder.resolve("service-account.json");
        Files.writeString(file, throwawayServiceAccount());

        var sender = new FcmConfig().devicePushSender(new FcmProperties(file.toString()), Clock.systemUTC());

        assertThat(sender.enabled()).isTrue();
        assertThat(FcmConfig.client(new FcmProperties(file.toString()))).as("the same app is reused").isNotNull();
    }

    @Test
    void callsToFcmHaveTimeoutsSoThatAHungGoogleNeverBlocksTheConsumers() throws Exception {
        var file = folder.resolve("service-account.json");
        Files.writeString(file, throwawayServiceAccount());

        FcmConfig.client(new FcmProperties(file.toString()));

        var options = FirebaseApp.getInstance(FcmConfig.APP_NAME).getOptions();
        assertThat(options.getConnectTimeout()).as("0 means waiting forever").isPositive();
        assertThat(options.getReadTimeout()).as("0 means waiting forever").isPositive();
        assertThat(options.getWriteTimeout()).as("0 means waiting forever").isPositive();
    }

    /** A service account with a key generated for the test: it is worth nothing outside it. */
    private static String throwawayServiceAccount() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var key = Base64.getEncoder().encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
        return """
                {"type":"service_account","project_id":"oneleft-test","private_key_id":"test",
                 "private_key":"-----BEGIN PRIVATE KEY-----\\n%s\\n-----END PRIVATE KEY-----\\n",
                 "client_email":"fcm@oneleft-test.iam.gserviceaccount.com","client_id":"1",
                 "token_uri":"https://oauth2.googleapis.com/token"}""".formatted(key);
    }
}
