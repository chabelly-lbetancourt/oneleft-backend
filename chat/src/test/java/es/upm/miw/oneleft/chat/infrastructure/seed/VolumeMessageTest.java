package es.upm.miw.oneleft.chat.infrastructure.seed;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** A record of the file becomes a message of the domain at the anchor, and a row of {@code chat_message}. */
class VolumeMessageTest {

    private static final Instant ANCHOR = Instant.parse("2026-12-13T11:00:00Z");

    private final VolumeMessage record = VolumeChatTestFile.sample().read().messages().getFirst();

    @Test
    void theSecondsAreRelativeToTheAnchor() {
        var message = this.record.at(ANCHOR);

        assertThat(message.id()).isEqualTo(VolumeIds.message(480, 1));
        assertThat(message.planId()).isEqualTo(VolumeIds.plan(480));
        assertThat(message.authorId()).isEqualTo(VolumeIds.person(7));
        assertThat(message.authorName()).isEqualTo("Nerea Vidal");
        assertThat(message.text()).isEqualTo("Llego cinco minutos antes, os espero en la puerta");
        assertThat(message.sentAt()).isEqualTo(Instant.parse("2026-12-13T10:40:00Z"));
        assertThat(message.planEndsAt()).isEqualTo(Instant.parse("2026-12-13T18:00:00Z"));
    }

    @Test
    void theRowHasEveryColumnWithItsInstantsInUtc() {
        var row = VolumeChatStore.row(this.record.at(ANCHOR));

        assertThat(row.getParameterNames()).containsExactlyInAnyOrder("id", "planId", "authorId", "authorName",
                "text", "sentAt", "planEndsAt");
        assertThat(row.getValue("id")).isEqualTo(VolumeIds.message(480, 1));
        assertThat(row.getValue("authorName")).isEqualTo("Nerea Vidal");
        assertThat(row.getValue("sentAt")).isEqualTo(OffsetDateTime.of(2026, 12, 13, 10, 40, 0, 0, ZoneOffset.UTC));
        assertThat(row.getValue("planEndsAt"))
                .isEqualTo(OffsetDateTime.of(2026, 12, 13, 18, 0, 0, 0, ZoneOffset.UTC));
    }
}
