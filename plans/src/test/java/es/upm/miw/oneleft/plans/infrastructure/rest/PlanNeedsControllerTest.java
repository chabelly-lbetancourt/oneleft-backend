package es.upm.miw.oneleft.plans.infrastructure.rest;

import com.jayway.jsonpath.JsonPath;
import es.upm.miw.oneleft.plans.TestcontainersConfiguration;
import es.upm.miw.oneleft.plans.domain.model.ConcurrentPlanUpdateException;
import es.upm.miw.oneleft.plans.domain.port.in.PersonalDataUseCase;
import es.upm.miw.oneleft.plans.domain.port.out.PlanRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-041 with a real PostgreSQL: the organizer says what their plan needs and what it costs each person, the group
 * says what each one brings, and everyone who sees the plan sees it. The plans created are removed at the end, and
 * their material with them.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PlanNeedsControllerTest {

    private static final String NEEDS = ", \"costPerPerson\": {\"amountCents\": 600, \"currency\": \"EUR\"}, "
            + "\"material\": [{\"name\": \" Padel racket \"}, {\"name\": \"Balls\"}]";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PersonalDataUseCase personalData;

    @Autowired
    private PlanRepository plans;

    private final List<UUID> created = new ArrayList<>();
    private final double latitude = ThreadLocalRandom.current().nextDouble(-70, -65);
    private final double longitude = ThreadLocalRandom.current().nextDouble(-60, -50);
    private final String ana = UUID.randomUUID().toString();
    private final String lucia = UUID.randomUUID().toString();
    private final String diego = UUID.randomUUID().toString();
    private final String marta = UUID.randomUUID().toString();

    private static RequestPostProcessor user(String subject, String name) {
        return jwt().jwt(token -> token.subject(subject).claim("name", name));
    }

    @AfterEach
    void removePlans() {
        // Their material goes with the plan (ON DELETE CASCADE), and so do the people who joined
        created.forEach(id -> jdbc.update("DELETE FROM plan WHERE id = ?", id));
    }

    private ResultActions publishing(String needs) throws Exception {
        var body = """
                {"activity": "PADEL", "title": "Padel 2 vs 2", "startsAt": "%s", "spots": 3,
                 "meetingPoint": {"name": "Courts", "latitude": %s, "longitude": %s}%s}"""
                .formatted(Instant.now().plus(Duration.ofHours(2)), latitude, longitude, needs);
        return mockMvc.perform(post(PlanController.PLANS).with(user(ana, "Ana"))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String publish(String needs) throws Exception {
        var location = publishing(needs).andExpect(status().isCreated()).andReturn().getResponse()
                .getHeader("Location");
        var id = location.substring(location.lastIndexOf('/') + 1);
        created.add(UUID.fromString(id));
        return id;
    }

    private void join(String planId, String userId, String name) throws Exception {
        mockMvc.perform(post(PlanController.PLANS + "/" + planId + "/participants").with(user(userId, name)))
                .andExpect(status().is2xxSuccessful());
    }

    private static String detail(String planId) {
        return PlanController.PLANS + "/" + planId;
    }

    private static String cost(String planId) {
        return PlanController.PLANS + PlanNeedsController.COST.replace("{planId}", planId);
    }

    private static String material(String planId) {
        return PlanController.PLANS + PlanNeedsController.MATERIAL.replace("{planId}", planId);
    }

    private static String bringer(String planId, String itemId) {
        return material(planId) + "/" + itemId + "/bringer";
    }

    private ResultActions sending(MockHttpServletRequestBuilder request, String userId, String body)
            throws Exception {
        return mockMvc.perform(request.with(user(userId, "Test")).contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String itemId(String planId, int index) throws Exception {
        var json = mockMvc.perform(get(detail(planId)).with(user(ana, "Ana"))).andReturn().getResponse()
                .getContentAsString();
        return JsonPath.read(json, "$.material[" + index + "].id");
    }

    @Test
    void aPlanIsPublishedWithItsNeedsAndEveryoneWhoSeesItSeesThem() throws Exception {
        publishing(NEEDS).andExpect(status().isCreated())
                .andDo(result -> created.add(UUID.fromString(JsonPath.read(
                        result.getResponse().getContentAsString(), "$.id"))))
                .andExpect(jsonPath("$.costPerPerson.amountCents").value(600))
                .andExpect(jsonPath("$.costPerPerson.currency").value("EUR"))
                .andExpect(jsonPath("$.material[*].name", contains("Padel racket", "Balls")))
                .andExpect(jsonPath("$.material[0].covered").value(false))
                .andExpect(jsonPath("$.material[0].broughtBy").doesNotExist());
        var plain = publish("");

        // The detail, for someone who has not joined, and the card of the nearby search
        mockMvc.perform(get(detail(plain)).with(user(marta, "Marta"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.costPerPerson").doesNotExist())
                .andExpect(jsonPath("$.material", hasSize(0)));
        mockMvc.perform(get(PlanController.PLANS + PlanController.NEARBY + "?latitude=" + latitude + "&longitude="
                        + longitude + "&radius=1000").with(user(marta, "Marta"))).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.plan.id == '" + plain + "')].plan.material[*]", hasSize(0)))
                .andExpect(jsonPath("$[?(@.plan.id != '" + plain + "')].plan.costPerPerson.amountCents",
                        contains(600)))
                .andExpect(jsonPath("$[?(@.plan.id != '" + plain + "')].plan.material[*].name",
                        contains("Padel racket", "Balls")));
        mockMvc.perform(get(PlanController.PLANS + PlanController.MINE).with(user(ana, "Ana")))
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void needsThatAreNotValidAreRejectedWithTheirCodeAndNothingIsPublished() throws Exception {
        var tooMany = ", \"material\": [" + "{\"name\": \"Ball\"},".repeat(20) + "{\"name\": \"Ball\"}]";
        var invalid = List.of(
                List.of(", \"costPerPerson\": {\"amountCents\": -1, \"currency\": \"EUR\"}", "plan.cost.amount"),
                List.of(", \"costPerPerson\": {\"amountCents\": 100001, \"currency\": \"EUR\"}", "plan.cost.amount"),
                List.of(", \"costPerPerson\": {\"currency\": \"EUR\"}", "plan.cost.amount"),
                List.of(", \"costPerPerson\": {\"amountCents\": 5.99, \"currency\": \"EUR\"}", "plan.cost.amount"),
                List.of(", \"costPerPerson\": {\"amountCents\": 600, \"currency\": \"USD\"}", "plan.cost.currency"),
                List.of(", \"costPerPerson\": {\"amountCents\": 600}", "plan.cost.currency"),
                List.of(", \"material\": [{\"name\": \" \"}]", "plan.material.name"),
                List.of(", \"material\": [{}]", "plan.material.name"),
                List.of(", \"material\": [null]", "plan.material.name"),
                List.of(", \"material\": [{\"name\": \"" + "x".repeat(61) + "\"}]", "plan.material.name"),
                List.of(tooMany, "plan.material.limit"));
        for (var needs : invalid) {
            publishing(needs.getFirst()).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(needs.getLast()));
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan WHERE organizer_id = ?", Integer.class,
                UUID.fromString(ana))).isZero();
    }

    @Test
    void theOrganizerChangesTheCostAndTheMaterialOfTheirPlan() throws Exception {
        var plan = publish("");

        sending(put(cost(plan)), ana, "{\"amountCents\": 1250, \"currency\": \"EUR\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.costPerPerson.amountCents").value(1250));
        sending(put(cost(plan)), ana, "{\"amountCents\": 0, \"currency\": \"EUR\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.costPerPerson.amountCents").value(0));
        sending(post(material(plan)), ana, "{\"name\": \"Padel racket\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.material", hasSize(1)));
        sending(post(material(plan)), ana, "{\"name\": \"Balls\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.material[*].name", contains("Padel racket", "Balls")));
        // A retry of the same request, or the same thing written again, lists nothing twice
        sending(post(material(plan)), ana, "{\"name\": \" balls \"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("plan.material.repeated"));

        // Never a decimal number: it is not rounded
        sending(put(cost(plan)), ana, "{\"amountCents\": 12.5, \"currency\": \"EUR\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("plan.cost.amount"));
        sending(put(cost(plan)), ana, "{\"amountCents\": 100001, \"currency\": \"EUR\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("plan.cost.amount"));
        sending(put(cost(plan)), ana, "{\"amountCents\": 500, \"currency\": \"GBP\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("plan.cost.currency"));
        sending(post(material(plan)), ana, "{}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("plan.material.name"));
        assertThat(jdbc.queryForMap("SELECT cost_per_person_cents, cost_currency FROM plan WHERE id = ?",
                UUID.fromString(plan))).containsEntry("cost_per_person_cents", 0).containsEntry("cost_currency", "EUR");

        mockMvc.perform(delete(material(plan) + "/" + itemId(plan, 0)).with(user(ana, "Ana")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.material[*].name", contains("Balls")));
        mockMvc.perform(delete(material(plan) + "/" + UUID.randomUUID()).with(user(ana, "Ana")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("plan.material.notFound"));
        mockMvc.perform(delete(cost(plan)).with(user(ana, "Ana"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.costPerPerson").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_material WHERE plan_id = ?", Integer.class,
                UUID.fromString(plan))).isEqualTo(1);
    }

    @Test
    void nobodyButTheOrganizerWritesTheNeedsAndNobodyWithoutASessionReachesThem() throws Exception {
        var plan = publish(NEEDS);
        var racket = itemId(plan, 0);
        join(plan, lucia, "Lucía");

        // A participant and someone from outside: the same answer
        for (var other : List.of(lucia, marta)) {
            sending(put(cost(plan)), other, "{\"amountCents\": 1, \"currency\": \"EUR\"}")
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("plan.notOrganizer"));
            mockMvc.perform(delete(cost(plan)).with(user(other, "Test"))).andExpect(status().isForbidden());
            sending(post(material(plan)), other, "{\"name\": \"Water\"}").andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("plan.notOrganizer"));
            mockMvc.perform(delete(material(plan) + "/" + racket).with(user(other, "Test")))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(put(cost(plan)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountCents\": 1, \"currency\": \"EUR\"}")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete(cost(plan))).andExpect(status().isUnauthorized());
        mockMvc.perform(post(material(plan)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Water\"}")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete(material(plan) + "/" + racket)).andExpect(status().isUnauthorized());
        mockMvc.perform(put(bringer(plan, racket))).andExpect(status().isUnauthorized());
        mockMvc.perform(delete(bringer(plan, racket))).andExpect(status().isUnauthorized());
        sending(put(cost(UUID.randomUUID().toString())), ana, "{\"amountCents\": 1, \"currency\": \"EUR\"}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("plan.notFound"));

        mockMvc.perform(get(detail(plan)).with(user(ana, "Ana")))
                .andExpect(jsonPath("$.costPerPerson.amountCents").value(600))
                .andExpect(jsonPath("$.material", hasSize(2)));
    }

    @Test
    void theGroupSaysWhatEachOneBringsAndOnlyTheGroupSeesWho() throws Exception {
        var plan = publish(NEEDS);
        var racket = itemId(plan, 0);
        var balls = itemId(plan, 1);
        join(plan, lucia, "Lucía");
        join(plan, diego, "Diego");

        mockMvc.perform(put(bringer(plan, racket)).with(user(lucia, "Lucía"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.material[0].covered").value(true))
                .andExpect(jsonPath("$.material[0].broughtBy").value(lucia))
                .andExpect(jsonPath("$.material[0].broughtByName").value("Lucía"))
                .andExpect(jsonPath("$.material[1].covered").value(false));
        mockMvc.perform(put(bringer(plan, racket)).with(user(diego, "Diego"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("plan.material.taken"));
        mockMvc.perform(put(bringer(plan, balls)).with(user(marta, "Marta"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("plan.notParticipant"));
        mockMvc.perform(put(bringer(plan, UUID.randomUUID().toString())).with(user(diego, "Diego")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("plan.material.notFound"));
        mockMvc.perform(put(bringer(plan, balls)).with(user(ana, "Ana"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.material[1].broughtByName").value("Ana"));

        // Someone who has not joined sees that it is covered, not by whom
        mockMvc.perform(get(detail(plan)).with(user(marta, "Marta")))
                .andExpect(jsonPath("$.material[0].covered").value(true))
                .andExpect(jsonPath("$.material[0].broughtBy").doesNotExist())
                .andExpect(jsonPath("$.material[0].broughtByName").doesNotExist());
        mockMvc.perform(get(detail(plan)).with(user(diego, "Diego")))
                .andExpect(jsonPath("$.material[0].broughtBy").value(lucia));

        // Diego cannot take back what Lucía brings; when she leaves the plan, it is missing again
        mockMvc.perform(delete(bringer(plan, racket)).with(user(diego, "Diego"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.material[0].broughtBy").value(lucia));
        mockMvc.perform(delete(detail(plan) + "/participants/me").with(user(lucia, "Lucía")))
                .andExpect(status().isOk());
        mockMvc.perform(get(detail(plan)).with(user(diego, "Diego")))
                .andExpect(jsonPath("$.material[0].covered").value(false))
                .andExpect(jsonPath("$.material[1].covered").value(true));
        mockMvc.perform(delete(bringer(plan, balls)).with(user(ana, "Ana"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.material[1].covered").value(false));
    }

    @Test
    void aPersonDownloadsWhatTheyAskedForAndBringAndTheirDeletionFreesIt() throws Exception {
        var plan = publish(NEEDS);
        var racket = itemId(plan, 0);
        join(plan, lucia, "Lucía");
        mockMvc.perform(put(bringer(plan, racket)).with(user(lucia, "Lucía"))).andExpect(status().isOk());
        var readBefore = plans.findById(UUID.fromString(plan)).orElseThrow();

        mockMvc.perform(get(MyDataController.MY_DATA).with(user(lucia, "Lucía"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.materialBrought[*].name", contains("Padel racket")))
                .andExpect(jsonPath("$.materialRequested", hasSize(0)));
        mockMvc.perform(get(MyDataController.MY_DATA).with(user(ana, "Ana"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.materialRequested[*].name", contains("Padel racket", "Balls")))
                .andExpect(jsonPath("$.materialBrought", hasSize(0)))
                .andExpect(jsonPath("$.plansOrganized[0].cost_per_person_cents").value(600))
                .andExpect(jsonPath("$.plansOrganized[0].cost_currency").value("EUR"));

        personalData.erase(UUID.fromString(lucia));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_material WHERE brought_by = ?", Integer.class,
                UUID.fromString(lucia))).isZero();
        // A save that had read the plan before the deletion cannot write her back: it has to read it again
        assertThat(plans.findById(UUID.fromString(plan)).orElseThrow().version())
                .isGreaterThan(readBefore.version());
        assertThatThrownBy(() -> plans.save(readBefore)).isInstanceOf(ConcurrentPlanUpdateException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_material WHERE brought_by = ?", Integer.class,
                UUID.fromString(lucia))).isZero();
        mockMvc.perform(get(detail(plan)).with(user(ana, "Ana")))
                .andExpect(jsonPath("$.material", hasSize(2)))
                .andExpect(jsonPath("$.material[0].covered").value(false));
    }

    @Test
    void whenTwoSayAtOnceThatTheyBringTheSameThingOnlyOneKeepsIt() throws Exception {
        var plan = publish(NEEDS);
        var racket = itemId(plan, 0);
        join(plan, lucia, "Lucía");
        join(plan, diego, "Diego");
        var start = new CountDownLatch(1);
        List<Callable<String>> attempts = new ArrayList<>();
        for (var person : List.of(lucia, diego)) {
            attempts.add(() -> {
                start.await();
                var response = mockMvc.perform(put(bringer(plan, racket)).with(user(person, "Test"))).andReturn()
                        .getResponse();
                return response.getStatus() == 200 ? "200"
                        : response.getStatus() + " " + JsonPath.read(response.getContentAsString(), "$.code");
            });
        }

        var outcomes = new ArrayList<String>();
        try (var executor = Executors.newFixedThreadPool(attempts.size())) {
            List<Future<String>> results = attempts.stream().map(executor::submit).toList();
            start.countDown();
            for (var result : results) {
                outcomes.add(result.get());
            }
        }

        assertThat(outcomes).containsExactlyInAnyOrder("200", "409 plan.material.taken");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_material WHERE plan_id = ? AND brought_by IS NOT "
                + "NULL", Integer.class, UUID.fromString(plan))).isEqualTo(1);
    }
}
