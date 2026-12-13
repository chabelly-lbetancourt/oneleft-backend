package es.upm.miw.oneleft.notifications.infrastructure.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitConfig {

    /** Events of the plans service. */
    public static final String PLANS_EXCHANGE = "oneleft.plans";
    public static final String PLAN_PUBLISHED = "plan.published";
    /**
     * Durable queue shared by every replica of this service: each published plan is handled once, and plans published
     * while the service is down are processed when it comes back.
     */
    public static final String PLAN_PUBLISHED_QUEUE = "notifications.plan-published";
    public static final String PLAN_REMINDER = "plan.reminder";
    /** Durable and shared like the one above: each reminder (HU-007) is sent once, even by several replicas. */
    public static final String PLAN_REMINDER_QUEUE = "notifications.plan-reminder";
    public static final String PLAN_CANCELLED = "plan.cancelled";
    /** Durable and shared too: each cancellation (HU-039) is notified once. */
    public static final String PLAN_CANCELLED_QUEUE = "notifications.plan-cancelled";
    public static final String PLAN_JOINED = "plan.joined";
    /** Durable and shared too: each join (HU-012) tells whether a notice worked, once. */
    public static final String PLAN_JOINED_QUEUE = "notifications.plan-joined";
    public static final String PLAN_LEFT = "plan.left";
    /** Durable and shared too: each departure (HU-023) is notified to the Android devices once (frontend#55). */
    public static final String PLAN_LEFT_QUEUE = "notifications.plan-left";

    /** Notices for the app, relayed by the plans service through each person's real-time stream. */
    public static final String NOTIFICATIONS_EXCHANGE = "oneleft.notifications";
    /** Blocks of the social service (HU-033), copied through a durable queue shared by every replica */
    public static final String SOCIAL_EXCHANGE = "oneleft.social";
    public static final String USER_BLOCKED = "user.blocked";
    public static final String USER_UNBLOCKED = "user.unblocked";
    public static final String BLOCKS_QUEUE = "notifications.blocks";
    public static final String NEARBY_PLAN = "notification.nearby-plan";
    /** What the level of each person is worth (HU-063), copied through a durable queue shared by every replica */
    public static final String REPUTATION_EXCHANGE = "oneleft.reputation";
    public static final String PERKS_CHANGED = "reputation.perks-changed";
    public static final String PERKS_QUEUE = "notifications.perks";

    @Bean
    TopicExchange plansExchange() {
        return new TopicExchange(PLANS_EXCHANGE, true, false);
    }

    @Bean
    TopicExchange notificationsExchange() {
        return new TopicExchange(NOTIFICATIONS_EXCHANGE, true, false);
    }

    @Bean
    Queue planPublishedQueue() {
        return QueueBuilder.durable(PLAN_PUBLISHED_QUEUE).build();
    }

    @Bean
    Binding planPublishedBinding(Queue planPublishedQueue, TopicExchange plansExchange) {
        return BindingBuilder.bind(planPublishedQueue).to(plansExchange).with(PLAN_PUBLISHED);
    }

    @Bean
    Queue planReminderQueue() {
        return QueueBuilder.durable(PLAN_REMINDER_QUEUE).build();
    }

    @Bean
    Binding planReminderBinding(Queue planReminderQueue, TopicExchange plansExchange) {
        return BindingBuilder.bind(planReminderQueue).to(plansExchange).with(PLAN_REMINDER);
    }

    @Bean
    Queue planJoinedQueue() {
        return QueueBuilder.durable(PLAN_JOINED_QUEUE).build();
    }

    @Bean
    Binding planJoinedBinding(Queue planJoinedQueue, TopicExchange plansExchange) {
        return BindingBuilder.bind(planJoinedQueue).to(plansExchange).with(PLAN_JOINED);
    }

    @Bean
    Queue planLeftQueue() {
        return QueueBuilder.durable(PLAN_LEFT_QUEUE).build();
    }

    @Bean
    Binding planLeftBinding(Queue planLeftQueue, TopicExchange plansExchange) {
        return BindingBuilder.bind(planLeftQueue).to(plansExchange).with(PLAN_LEFT);
    }

    @Bean
    TopicExchange socialExchange() {
        return new TopicExchange(SOCIAL_EXCHANGE, true, false);
    }

    @Bean
    Queue blocksQueue() {
        return QueueBuilder.durable(BLOCKS_QUEUE).build();
    }

    @Bean
    Binding blockedBinding(Queue blocksQueue, TopicExchange socialExchange) {
        return BindingBuilder.bind(blocksQueue).to(socialExchange).with(USER_BLOCKED);
    }

    @Bean
    Binding unblockedBinding(Queue blocksQueue, TopicExchange socialExchange) {
        return BindingBuilder.bind(blocksQueue).to(socialExchange).with(USER_UNBLOCKED);
    }

    @Bean
    TopicExchange reputationExchange() {
        return new TopicExchange(REPUTATION_EXCHANGE, true, false);
    }

    @Bean
    Queue perksQueue() {
        return QueueBuilder.durable(PERKS_QUEUE).build();
    }

    @Bean
    Binding perksBinding(Queue perksQueue, TopicExchange reputationExchange) {
        return BindingBuilder.bind(perksQueue).to(reputationExchange).with(PERKS_CHANGED);
    }

    @Bean
    Queue planCancelledQueue() {
        return QueueBuilder.durable(PLAN_CANCELLED_QUEUE).build();
    }

    @Bean
    Binding planCancelledBinding(Queue planCancelledQueue, TopicExchange plansExchange) {
        return BindingBuilder.bind(planCancelledQueue).to(plansExchange).with(PLAN_CANCELLED);
    }

    /**
     * Events travel as JSON. Each service reads them into its own classes (the listener's parameter), never into the
     * sender's: the JSON fields are the contract, not the Java types.
     */
    @Bean
    MessageConverter jsonMessageConverter() {
        var converter = new JacksonJsonMessageConverter();
        converter.setAlwaysConvertToInferredType(true);
        return converter;
    }
}
