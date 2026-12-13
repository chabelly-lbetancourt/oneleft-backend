package es.upm.miw.oneleft.plans.infrastructure.messaging;

import es.upm.miw.oneleft.plans.domain.model.PlanArrival;
import es.upm.miw.oneleft.plans.domain.model.PlanAttendanceClosed;
import es.upm.miw.oneleft.plans.domain.model.JoinRequested;
import es.upm.miw.oneleft.plans.domain.model.PlanCancelled;
import es.upm.miw.oneleft.plans.domain.model.PlanCheckedIn;
import es.upm.miw.oneleft.plans.domain.model.PlanJoined;
import es.upm.miw.oneleft.plans.domain.model.PlanLeftEvent;
import es.upm.miw.oneleft.plans.domain.model.PlanNeedsChanged;
import es.upm.miw.oneleft.plans.domain.model.PlanPublished;
import es.upm.miw.oneleft.plans.domain.model.PlanReminder;
import es.upm.miw.oneleft.plans.domain.model.RequestDecided;
import es.upm.miw.oneleft.plans.domain.port.out.AttendancePublisher;
import es.upm.miw.oneleft.plans.domain.port.out.PlanEventPublisher;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * Output adapter: publishes plan events to the {@code oneleft.plans} RabbitMQ exchange.
 */
@Component
public class RabbitPlanEventPublisher implements PlanEventPublisher, AttendancePublisher {

    private final RabbitTemplate rabbit;

    public RabbitPlanEventPublisher(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
    }

    @Override
    public void publish(PlanPublished event) {
        rabbit.convertAndSend(RabbitConfig.PLANS_EXCHANGE, RabbitConfig.PLAN_PUBLISHED, event);
    }

    @Override
    public void publish(PlanJoined event) {
        rabbit.convertAndSend(RabbitConfig.PLANS_EXCHANGE, RabbitConfig.PLAN_JOINED, event);
    }

    @Override
    public void publish(PlanLeftEvent event) {
        rabbit.convertAndSend(RabbitConfig.PLANS_EXCHANGE, RabbitConfig.PLAN_LEFT, event);
    }

    @Override
    public void publish(PlanReminder event) {
        rabbit.convertAndSend(RabbitConfig.PLANS_EXCHANGE, RabbitConfig.PLAN_REMINDER, event);
    }

    @Override
    public void publish(PlanCancelled event) {
        rabbit.convertAndSend(RabbitConfig.PLANS_EXCHANGE, RabbitConfig.PLAN_CANCELLED, event);
    }

    @Override
    public void publish(PlanArrival event) {
        rabbit.convertAndSend(RabbitConfig.PLANS_EXCHANGE, RabbitConfig.PLAN_ARRIVAL, event);
    }

    @Override
    public void publish(JoinRequested event) {
        rabbit.convertAndSend(RabbitConfig.PLANS_EXCHANGE, RabbitConfig.JOIN_REQUESTED, event);
    }

    @Override
    public void publish(RequestDecided event) {
        rabbit.convertAndSend(RabbitConfig.PLANS_EXCHANGE, RabbitConfig.REQUEST_DECIDED, event);
    }

    @Override
    public void publish(PlanCheckedIn event) {
        rabbit.convertAndSend(RabbitConfig.PLANS_EXCHANGE, RabbitConfig.PLAN_CHECKED_IN, event);
    }

    @Override
    public void publish(PlanNeedsChanged event) {
        rabbit.convertAndSend(RabbitConfig.PLANS_EXCHANGE, RabbitConfig.PLAN_NEEDS_CHANGED, event);
    }

    @Override
    public void publish(PlanAttendanceClosed event) {
        rabbit.convertAndSend(RabbitConfig.PLANS_EXCHANGE, RabbitConfig.PLAN_ATTENDANCE_CLOSED, event);
    }
}
