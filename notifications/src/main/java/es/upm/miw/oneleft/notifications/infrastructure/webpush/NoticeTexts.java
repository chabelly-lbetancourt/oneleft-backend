package es.upm.miw.oneleft.notifications.infrastructure.webpush;

import es.upm.miw.oneleft.notifications.domain.model.Activity;
import es.upm.miw.oneleft.notifications.domain.model.NearbyPlanNotice;
import es.upm.miw.oneleft.notifications.domain.model.ParticipationNotice;
import es.upm.miw.oneleft.notifications.domain.model.PlanCancellation;
import es.upm.miw.oneleft.notifications.domain.model.PlanReminder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.Map;

/**
 * Text of a system notification in the language of the browser's subscription or of the Android device (FCM). Inside
 * the app the web writes the notice itself with its translation files; here the server has to, because the
 * notification is shown with the app closed.
 */
public final class NoticeTexts {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final Locale SPANISH_LOCALE = Locale.forLanguageTag("es");
    /** Names of every activity (HU-068); «other» is only «Other activity»: the plan page has its own text. */
    private static final Map<Activity, String> SPANISH = Map.ofEntries(
            Map.entry(Activity.PADEL, "Pádel"),
            Map.entry(Activity.FOOTBALL, "Fútbol"),
            Map.entry(Activity.BASKETBALL, "Baloncesto"),
            Map.entry(Activity.TENNIS, "Tenis"),
            Map.entry(Activity.RUNNING, "Running"),
            Map.entry(Activity.CYCLING, "Ciclismo"),
            Map.entry(Activity.HIKING, "Senderismo"),
            Map.entry(Activity.VOLLEYBALL, "Vóley"),
            Map.entry(Activity.SWIMMING, "Natación"),
            Map.entry(Activity.CLIMBING, "Escalada"),
            Map.entry(Activity.GYM, "Gimnasio"),
            Map.entry(Activity.YOGA, "Yoga"),
            Map.entry(Activity.SKATING, "Patinaje"),
            Map.entry(Activity.PADEL_SURF, "Pádel surf"),
            Map.entry(Activity.PING_PONG, "Pin-pon"),
            Map.entry(Activity.PETANQUE, "Petanca"),
            Map.entry(Activity.CINEMA, "Cine"),
            Map.entry(Activity.CONCERTS, "Conciertos"),
            Map.entry(Activity.THEATER, "Teatro"),
            Map.entry(Activity.MUSEUMS_EXHIBITIONS, "Museos y exposiciones"),
            Map.entry(Activity.BOARD_GAMES, "Juegos de mesa"),
            Map.entry(Activity.VIDEO_GAMES, "Videojuegos"),
            Map.entry(Activity.DANCING, "Baile"),
            Map.entry(Activity.LANGUAGE_EXCHANGE, "Intercambio de idiomas"),
            Map.entry(Activity.ESCAPE_ROOM, "Escape room"),
            Map.entry(Activity.TAPAS, "Tapas"),
            Map.entry(Activity.MEAL, "Comida o cena"),
            Map.entry(Activity.COFFEE, "Café"),
            Map.entry(Activity.OTHER, "Otra actividad"));
    private static final Map<Activity, String> ENGLISH = Map.ofEntries(
            Map.entry(Activity.PADEL, "Padel"),
            Map.entry(Activity.FOOTBALL, "Football"),
            Map.entry(Activity.BASKETBALL, "Basketball"),
            Map.entry(Activity.TENNIS, "Tennis"),
            Map.entry(Activity.RUNNING, "Running"),
            Map.entry(Activity.CYCLING, "Cycling"),
            Map.entry(Activity.HIKING, "Hiking"),
            Map.entry(Activity.VOLLEYBALL, "Volleyball"),
            Map.entry(Activity.SWIMMING, "Swimming"),
            Map.entry(Activity.CLIMBING, "Climbing"),
            Map.entry(Activity.GYM, "Gym"),
            Map.entry(Activity.YOGA, "Yoga"),
            Map.entry(Activity.SKATING, "Skating"),
            Map.entry(Activity.PADEL_SURF, "Padel surf"),
            Map.entry(Activity.PING_PONG, "Ping-pong"),
            Map.entry(Activity.PETANQUE, "Petanque"),
            Map.entry(Activity.CINEMA, "Cinema"),
            Map.entry(Activity.CONCERTS, "Concerts"),
            Map.entry(Activity.THEATER, "Theatre"),
            Map.entry(Activity.MUSEUMS_EXHIBITIONS, "Museums and exhibitions"),
            Map.entry(Activity.BOARD_GAMES, "Board games"),
            Map.entry(Activity.VIDEO_GAMES, "Video games"),
            Map.entry(Activity.DANCING, "Dancing"),
            Map.entry(Activity.LANGUAGE_EXCHANGE, "Language exchange"),
            Map.entry(Activity.ESCAPE_ROOM, "Escape room"),
            Map.entry(Activity.TAPAS, "Tapas"),
            Map.entry(Activity.MEAL, "Meal"),
            Map.entry(Activity.COFFEE, "Coffee"),
            Map.entry(Activity.OTHER, "Other activity"));

    private NoticeTexts() {
    }

    public static String title(NearbyPlanNotice notice, String language) {
        return (english(language) ? "Plan nearby: " : "Plan cerca: ") + notice.title();
    }

    public static String body(NearbyPlanNotice notice, String language, Clock clock) {
        var when = when(notice.startsAt(), language, clock);
        var km = String.format(english(language) ? Locale.ENGLISH : SPANISH_LOCALE, "%.1f",
                notice.distanceMeters() / 1000.0);
        var spots = notice.freeSpots();
        return english(language)
                ? "%s %s · %s · %s km away · %d %s left".formatted(ENGLISH.get(notice.activity()), when,
                notice.placeName(), km, spots, spots == 1 ? "spot" : "spots")
                : "%s %s · %s · a %s km · %s %d".formatted(SPANISH.get(notice.activity()), when,
                notice.placeName(), km, spots == 1 ? "Falta" : "Faltan", spots);
    }

    public static String title(PlanReminder reminder, String language) {
        return (english(language) ? "Starting soon: " : "Empieza pronto: ") + reminder.title();
    }

    public static String body(PlanReminder reminder, String language, Clock clock) {
        var when = capitalized(when(reminder.startsAt(), language, clock));
        return english(language)
                ? "%s · %s. Tap to see who is going.".formatted(when, reminder.placeName())
                : "%s · %s. Toca para ver quién va.".formatted(when, reminder.placeName());
    }

    public static String title(PlanCancellation cancellation, String language) {
        return (english(language) ? "Plan cancelled: " : "Plan cancelado: ") + cancellation.title();
    }

    public static String body(PlanCancellation cancellation, String language, Clock clock) {
        var when = when(cancellation.startsAt(), language, clock);
        if (cancellation.byOrganizer()) {
            return english(language)
                    ? "Its organizer cancelled it. It was %s · %s.".formatted(when, cancellation.placeName())
                    : "Quien lo organizaba lo ha cancelado. Era %s · %s.".formatted(when, cancellation.placeName());
        }
        return english(language)
                ? "Not enough people joined. It was %s · %s.".formatted(when, cancellation.placeName())
                : "No se llegó al mínimo de participantes. Era %s · %s.".formatted(when, cancellation.placeName());
    }

    /**
     * «at 18:00», or «on Tuesday at 18:00» when the plan is not today: plans start up to two days ahead, so the time
     * alone could be today, tomorrow or the day after. The day of the week stays right even if the message arrives
     * late, which «tomorrow» would not.
     */
    private static String when(Instant startsAt, String language, Clock clock) {
        var start = startsAt.atZone(clock.getZone());
        var time = TIME.format(start);
        var today = start.toLocalDate().equals(LocalDate.now(clock));
        if (english(language)) {
            return today ? "at " + time
                    : "on " + start.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " at " + time;
        }
        return today ? "a las " + time
                : "el " + start.getDayOfWeek().getDisplayName(TextStyle.FULL, SPANISH_LOCALE) + " a las " + time;
    }

    private static String capitalized(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    /** Who joined or left one of the organizer's plans, or the spot that is now theirs (frontend#55). */
    public static String title(ParticipationNotice notice, String language) {
        var english = english(language);
        var prefix = switch (notice.kind()) {
            case JOINED -> english ? "Someone joined: " : "Nueva persona en tu plan: ";
            case LEFT -> english ? "Someone left: " : "Alguien ha salido: ";
            case SPOT_FREED -> english ? "You have a spot: " : "Tienes plaza: ";
        };
        return prefix + notice.title();
    }

    public static String body(ParticipationNotice notice, String language, Clock clock) {
        var english = english(language);
        var person = name(notice.personName(), english);
        return switch (notice.kind()) {
            case JOINED -> (english ? "%s joined. %s" : "%s se ha apuntado. %s")
                    .formatted(person, spotsLeft(notice.freeSpots(), english));
            case LEFT -> left(person, notice, english);
            case SPOT_FREED -> (english ? "A spot was freed and it is yours. It starts %s."
                    : "Se ha liberado una plaza y es tuya. Empieza %s.")
                    .formatted(when(notice.startsAt(), language, clock));
        };
    }

    private static String left(String person, ParticipationNotice notice, boolean english) {
        if (notice.promotedName() == null) {
            return (english ? "%s left. %s" : "%s ha salido. %s")
                    .formatted(person, spotsLeft(notice.freeSpots(), english));
        }
        return english
                ? "%s left and %s came in from the waiting list.".formatted(person, notice.promotedName())
                : "%s ha salido y %s entra desde la lista de espera.".formatted(person, notice.promotedName());
    }

    private static String spotsLeft(int freeSpots, boolean english) {
        if (freeSpots <= 0) {
            return english ? "The plan is full." : "El plan está completo.";
        }
        if (english) {
            return freeSpots == 1 ? "1 spot left." : freeSpots + " spots left.";
        }
        return freeSpots == 1 ? "Falta 1." : "Faltan " + freeSpots + ".";
    }

    private static String name(String name, boolean english) {
        if (name == null || name.isBlank()) {
            return english ? "Someone" : "Alguien";
        }
        return name;
    }

    private static boolean english(String language) {
        return "en".equals(language);
    }
}
