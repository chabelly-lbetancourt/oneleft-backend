package es.upm.miw.oneleft.notifications.infrastructure.persistence;

import es.upm.miw.oneleft.notifications.domain.model.DeviceToken;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "device_token")
class DeviceTokenEntity {

    @Id
    private String token;
    @Column(name = "user_id")
    private UUID userId;
    private String language;
    @Column(name = "registered_at")
    private Instant registeredAt;

    protected DeviceTokenEntity() {
    }

    static DeviceTokenEntity of(DeviceToken device, Instant now) {
        var entity = new DeviceTokenEntity();
        entity.token = device.token();
        entity.userId = device.userId();
        entity.language = device.language();
        entity.registeredAt = now;
        return entity;
    }

    DeviceToken toDomain() {
        return new DeviceToken(userId, token, language);
    }
}
