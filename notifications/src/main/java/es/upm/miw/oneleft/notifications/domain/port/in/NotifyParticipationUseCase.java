package es.upm.miw.oneleft.notifications.domain.port.in;

import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;

/**
 * Tells a person that the people of one of their plans changed (frontend#55), as a system notification of their
 * Android devices. Inside the app the plans service already shows it through the real-time stream.
 */
public interface NotifyParticipationUseCase {

    /** @return how many notifications were sent */
    int notifyParticipation(ParticipationNotice notice);
}
