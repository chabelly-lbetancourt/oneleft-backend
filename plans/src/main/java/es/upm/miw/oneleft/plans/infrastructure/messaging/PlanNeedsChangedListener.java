package es.upm.miw.oneleft.plans.infrastructure.messaging;

import es.upm.miw.oneleft.plans.domain.model.PlanNeedsChanged;
import es.upm.miw.oneleft.plans.infrastructure.realtime.UserEventSubscriptions;
import org.springframework.amqp.core.ExchangeTypes;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Input adapter: forwards each change of the cost or the material of a plan (HU-041) to the event stream of its
 * participants. The queue is anonymous, so every replica receives it.
 */
@Component
public class PlanNeedsChangedListener {

    private final UserEventSubscriptions subscriptions;

    public PlanNeedsChangedListener(UserEventSubscriptions subscriptions) {
        this.subscriptions = subscriptions;
    }

    @RabbitListener(bindings = @QueueBinding(value = @Queue,
            exchange = @Exchange(name = RabbitConfig.PLANS_EXCHANGE, type = ExchangeTypes.TOPIC),
            key = RabbitConfig.PLAN_NEEDS_CHANGED))
    public void onPlanNeedsChanged(PlanNeedsChanged event) {
        subscriptions.dispatch(event);
    }
}
