package es.upm.miw.oneleft.plans.infrastructure.persistence;

import es.upm.miw.oneleft.plans.domain.model.AccessibilityFeature;
import es.upm.miw.oneleft.plans.domain.model.Activity;
import es.upm.miw.oneleft.plans.domain.model.AudienceGender;
import es.upm.miw.oneleft.plans.domain.model.Level;
import es.upm.miw.oneleft.plans.domain.model.PlanStatus;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;
import org.locationtech.jts.geom.Point;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "plan")
public class PlanEntity {

    @Id
    private UUID id;

    @Column(name = "organizer_id", nullable = false)
    private UUID organizerId;

    @Column(name = "organizer_name", nullable = false, length = 50)
    private String organizerName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Activity activity;

    /** The name of the activity when it is «other» (HU-068). */
    @Column(name = "activity_other", length = 30)
    private String activityOther;

    @Column(nullable = false, length = 80)
    private String title;

    @Column(length = 280)
    private String description;

    @Column(name = "meeting_point", nullable = false, length = 100)
    private String meetingPoint;

    @Column(nullable = false, columnDefinition = "geometry(Point,4326)")
    private Point location;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(nullable = false)
    private int spots;

    @Column(nullable = false)
    private int occupied;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Level level;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PlanStatus status;

    @Column(name = "published_at", nullable = false)
    private Instant publishedAt;

    /** When the reminder was sent (HU-007); null while it is pending. */
    @Column(name = "reminded_at")
    private Instant remindedAt;

    /** Minimum of participants, its deadline and when it was reached (HU-039); all null without a minimum. */
    @Column(name = "min_participants")
    private Integer minParticipants;

    @Column(name = "minimum_deadline")
    private Instant minimumDeadline;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Version
    private long version;

    /**
     * Loaded in batches, so that listing 50 nearby plans does not run 50 extra queries. With a separate select
     * (not a join), because Hibernate cannot fetch two lists of the same entity in one join.
     */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "plan_participant", joinColumns = @JoinColumn(name = "plan_id"))
    @OrderBy("joinedAt")
    @BatchSize(size = 50)
    @Fetch(FetchMode.SELECT)
    private List<ParticipantEmbeddable> participants = new ArrayList<>();

    /** Waiting list (HU-023): the highest priority first (HU-063) and, among equals, in order of arrival. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "plan_waitlist", joinColumns = @JoinColumn(name = "plan_id"))
    @OrderBy("priority DESC, joinedAt")
    @BatchSize(size = 50)
    @Fetch(FetchMode.SELECT)
    private List<WaitingEmbeddable> waitlist = new ArrayList<>();

    /** The organizer chooses who comes (HU-069) */
    @Column(name = "requires_approval", nullable = false)
    private boolean requiresApproval;

    /** For whom the plan is (HU-070): gender ALL, WOMAN or MAN, and optional ages */
    @Enumerated(EnumType.STRING)
    @Column(name = "audience_gender", nullable = false, length = 5)
    private AudienceGender audienceGender = AudienceGender.ALL;

    @Column(name = "min_age")
    private Integer minAge;

    @Column(name = "max_age")
    private Integer maxAge;

    /** Requests for a spot (HU-069) */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "plan_join_request", joinColumns = @JoinColumn(name = "plan_id"))
    @OrderBy("requestedAt")
    @BatchSize(size = 50)
    @Fetch(FetchMode.SELECT)
    private List<JoinRequestEmbeddable> requests = new ArrayList<>();

    /** «On my way» and «running late» of the group (HU-040) */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "plan_arrival", joinColumns = @JoinColumn(name = "plan_id"))
    private List<ArrivalEmbeddable> arrivals = new ArrayList<>();

    /** What makes the place accessible (HU-046); in batches like the people, for the nearby search */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "plan_accessibility", joinColumns = @JoinColumn(name = "plan_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "feature", nullable = false, length = 30)
    @BatchSize(size = 50)
    @Fetch(FetchMode.SELECT)
    private Set<AccessibilityFeature> accessibility = new HashSet<>();

    /** What the plan is expected to cost each person (HU-041), in cents and with its currency; both null if unsaid */
    @Column(name = "cost_per_person_cents")
    private Integer costPerPersonCents;

    @Column(name = "cost_currency", length = 3)
    private String costCurrency;

    /** The material of the plan and who brings it (HU-041); in batches like the people, for the nearby search */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "plan_material", joinColumns = @JoinColumn(name = "plan_id"))
    @OrderBy("itemOrder")
    @BatchSize(size = 50)
    @Fetch(FetchMode.SELECT)
    private List<MaterialEmbeddable> material = new ArrayList<>();

    protected PlanEntity() {
    }

    @SuppressWarnings("java:S107")
    PlanEntity(UUID id, UUID organizerId, String organizerName, Activity activity, String activityOther, String title,
               String description,
               String meetingPoint, Point location, Instant startsAt, int spots, int occupied, Level level,
               PlanStatus status, Instant publishedAt, List<ParticipantEmbeddable> participants,
               List<WaitingEmbeddable> waitlist, Instant remindedAt, Integer minParticipants,
               Instant minimumDeadline, Instant confirmedAt, List<ArrivalEmbeddable> arrivals, boolean requiresApproval,
               List<JoinRequestEmbeddable> requests, AudienceGender audienceGender, Integer minAge, Integer maxAge,
               Set<AccessibilityFeature> accessibility, Integer costPerPersonCents, String costCurrency,
               List<MaterialEmbeddable> material, long version) {
        this.id = id;
        this.organizerId = organizerId;
        this.organizerName = organizerName;
        this.activity = activity;
        this.activityOther = activityOther;
        this.title = title;
        this.description = description;
        this.meetingPoint = meetingPoint;
        this.location = location;
        this.startsAt = startsAt;
        this.spots = spots;
        this.occupied = occupied;
        this.level = level;
        this.status = status;
        this.publishedAt = publishedAt;
        this.participants = new ArrayList<>(participants);
        this.waitlist = new ArrayList<>(waitlist);
        this.remindedAt = remindedAt;
        this.minParticipants = minParticipants;
        this.minimumDeadline = minimumDeadline;
        this.confirmedAt = confirmedAt;
        this.arrivals = new ArrayList<>(arrivals);
        this.requiresApproval = requiresApproval;
        this.requests = new ArrayList<>(requests);
        this.audienceGender = audienceGender;
        this.minAge = minAge;
        this.maxAge = maxAge;
        this.accessibility = new HashSet<>(accessibility);
        this.costPerPersonCents = costPerPersonCents;
        this.costCurrency = costCurrency;
        this.material = new ArrayList<>(material);
        this.version = version;
    }

    UUID getId() { return id; }
    UUID getOrganizerId() { return organizerId; }
    String getOrganizerName() { return organizerName; }
    Activity getActivity() { return activity; }
    String getActivityOther() { return activityOther; }
    String getTitle() { return title; }
    String getDescription() { return description; }
    String getMeetingPoint() { return meetingPoint; }
    Point getLocation() { return location; }
    Instant getStartsAt() { return startsAt; }
    int getSpots() { return spots; }
    int getOccupied() { return occupied; }
    Level getLevel() { return level; }
    PlanStatus getStatus() { return status; }
    Instant getPublishedAt() { return publishedAt; }
    List<ParticipantEmbeddable> getParticipants() { return participants; }
    List<WaitingEmbeddable> getWaitlist() { return waitlist; }
    boolean isRequiresApproval() { return requiresApproval; }
    List<JoinRequestEmbeddable> getRequests() { return requests; }
    AudienceGender getAudienceGender() { return audienceGender; }
    Integer getMinAge() { return minAge; }
    Integer getMaxAge() { return maxAge; }
    Set<AccessibilityFeature> getAccessibility() { return accessibility; }
    Integer getCostPerPersonCents() { return costPerPersonCents; }
    String getCostCurrency() { return costCurrency; }
    List<MaterialEmbeddable> getMaterial() { return material; }
    Instant getRemindedAt() { return remindedAt; }
    Integer getMinParticipants() { return minParticipants; }
    Instant getMinimumDeadline() { return minimumDeadline; }
    Instant getConfirmedAt() { return confirmedAt; }
    List<ArrivalEmbeddable> getArrivals() { return arrivals; }
    long getVersion() { return version; }
}
