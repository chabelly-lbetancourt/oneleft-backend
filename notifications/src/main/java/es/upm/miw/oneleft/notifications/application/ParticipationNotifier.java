package es.upm.miw.oneleft.notifications.application;

import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.port.in.NotifyParticipationUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Tells the organizer who joined or left their plan, and whoever was first on the waiting list that the spot is now
 * theirs (frontend#55). Like the reminder, it is about a plan of their own, so neither the quiet hours nor the daily
 * limit apply. Only Android devices get it: the web shows these notices inside the app.
 */
@Service
public class ParticipationNotifier implements NotifyParticipationUseCase {

    private static final Logger log = LoggerFactory.getLogger(ParticipationNotifier.class);

    private final DeviceNotifications devices;

    public ParticipationNotifier(DeviceNotifications devices) {
        this.devices = devices;
    }

    @Override
    public int notifyParticipation(ParticipationNotice notice) {
        var sent = devices.send(notice.recipientId(), notice);
        log.debug("Plan {}: {} notice sent to {} devices", notice.planId(), notice.kind(), sent);
        return sent;
    }
}
