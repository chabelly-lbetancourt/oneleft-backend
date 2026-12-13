package es.upm.miw.oneleft.notifications.domain.model;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * An Android device that gets the notices as system notifications through Firebase Cloud Messaging (frontend#55),
 * even with the app closed. The token identifies the app on that device; it belongs to one person at a time.
 *
 * @param language language of the notices shown by the system (the app's language when registering)
 */
public record DeviceToken(UUID userId, String token, String language) {

    /** FCM tokens are about 160 characters of base64url with a colon; the limit leaves room for longer ones. */
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_:.\\-]{32,1024}");

    public DeviceToken {
        if (token == null || !TOKEN.matcher(token).matches()) {
            throw new ValidationException("notifications.deviceToken", "The device token is not a valid FCM token");
        }
        language = "en".equals(language) ? "en" : "es";
    }
}
