package es.upm.miw.oneleft.notifications.infrastructure.fcm;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Firebase Cloud Messaging (frontend#55): the path of the JSON file of a service account of the Firebase project,
 * mounted from outside the image ({@code FCM_CREDENTIALS_FILE}). The file is a secret: never in the repository nor in
 * the logs. Without it FCM is off and the Android app only gets the notices while it is open.
 */
@ConfigurationProperties("oneleft.fcm")
public record FcmProperties(String credentialsFile) {

    public boolean configured() {
        return credentialsFile != null && !credentialsFile.isBlank();
    }
}
