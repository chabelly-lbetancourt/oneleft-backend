package es.upm.miw.oneleft.notifications.infrastructure.messaging;

import es.upm.miw.oneleft.notifications.domain.port.in.NotifyParticipationUseCase;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Input adapter: someone left a plan (HU-023), so the organizer and whoever came in from the waiting list get a system
 * notification on their Android devices (frontend#55).
 */
@Component
class PlanLeftListener {

    private final NotifyParticipationUseCase participation;

    PlanLeftListener(NotifyParticipationUseCase participation) {
        this.participation = participation;
    }

    @RabbitListener(queues = RabbitConfig.PLAN_LEFT_QUEUE)
    void onPlanLeft(PlanLeftMessage event) {
        event.toNotices().forEach(participation::notifyParticipation);
    }
}
