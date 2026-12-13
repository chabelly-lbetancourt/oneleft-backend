package es.upm.miw.oneleft.notifications.infrastructure.fcm;

import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;

/** The one call of Firebase Messaging the sender needs, so that the tests replace it without calling Google. */
@FunctionalInterface
interface FcmClient {

    void send(Message message) throws FirebaseMessagingException;
}
