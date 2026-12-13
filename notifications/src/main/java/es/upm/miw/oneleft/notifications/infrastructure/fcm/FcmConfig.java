package es.upm.miw.oneleft.notifications.infrastructure.fcm;

import com.google.auth.oauth2.ServiceAccountCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;
import es.upm.miw.oneleft.notifications.domain.port.out.DevicePushSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

/**
 * Connects to Firebase Cloud Messaging with the service account of {@link FcmProperties}. Without it the sender is off
 * and the rest of the service works the same (the E2E tests and the CI have no key); with a file that cannot be read,
 * the service does not start, so that a wrong deployment is noticed at once.
 */
@Configuration
class FcmConfig {

    /** Its own Firebase app, so that it never clashes with a default one. */
    static final String APP_NAME = "oneleft-notifications";
    /**
     * Firebase waits forever by default (0): a hung FCM would block the plan.joined and plan.left consumers and the
     * thread of the scheduled notices, so every call has a short limit, as the ranker client.
     */
    static final int CONNECT_TIMEOUT_MILLIS = 2_000;
    static final int READ_TIMEOUT_MILLIS = 5_000;
    private static final Logger log = LoggerFactory.getLogger(FcmConfig.class);

    @Bean
    DevicePushSender devicePushSender(FcmProperties properties, Clock clock) {
        return new FcmSender(client(properties), clock);
    }

    /** @return {@code null} when FCM is not configured */
    static FcmClient client(FcmProperties properties) {
        if (!properties.configured()) {
            log.info("FCM is off: FCM_CREDENTIALS_FILE is not set, Android devices only get the notices in the app");
            return null;
        }
        var messaging = FirebaseMessaging.getInstance(app(Path.of(properties.credentialsFile())));
        return messaging::send;
    }

    private static FirebaseApp app(Path credentialsFile) {
        for (var existing : FirebaseApp.getApps()) {
            if (existing.getName().equals(APP_NAME)) {
                return existing;
            }
        }
        try (var json = Files.newInputStream(credentialsFile)) {
            var credentials = ServiceAccountCredentials.fromStream(json);
            var app = FirebaseApp.initializeApp(FirebaseOptions.builder().setCredentials(credentials)
                    .setProjectId(credentials.getProjectId()).setConnectTimeout(CONNECT_TIMEOUT_MILLIS)
                    .setReadTimeout(READ_TIMEOUT_MILLIS).setWriteTimeout(READ_TIMEOUT_MILLIS).build(), APP_NAME);
            log.info("FCM is on for the Firebase project {}", credentials.getProjectId());
            return app;
        } catch (IOException e) {
            // Only the path: the content of the file is a secret
            throw new IllegalStateException("Cannot read the FCM service account in " + credentialsFile, e);
        }
    }
}
