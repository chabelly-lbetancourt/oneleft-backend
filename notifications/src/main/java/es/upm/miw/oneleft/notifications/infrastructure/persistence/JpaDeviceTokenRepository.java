package es.upm.miw.oneleft.notifications.infrastructure.persistence;

import es.upm.miw.oneleft.notifications.domain.model.DeviceToken;
import es.upm.miw.oneleft.notifications.domain.port.out.DeviceTokenRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@Repository
class JpaDeviceTokenRepository implements DeviceTokenRepository {

    private final SpringDataDeviceTokenRepository repository;
    private final Clock clock;

    JpaDeviceTokenRepository(SpringDataDeviceTokenRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    public void save(DeviceToken device) {
        repository.save(DeviceTokenEntity.of(device, clock.instant()));
    }

    @Override
    public List<DeviceToken> findByUser(UUID userId) {
        return repository.findByUserIdOrderByRegisteredAtDesc(userId).stream().map(DeviceTokenEntity::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public void keepNewest(UUID userId, int max) {
        var devices = repository.findByUserIdOrderByRegisteredAtDesc(userId);
        if (devices.size() > max) {
            repository.deleteAll(devices.subList(max, devices.size()));
        }
    }

    @Override
    @Transactional
    public void delete(String token) {
        repository.deleteById(token);
    }

    @Override
    @Transactional
    public void delete(UUID userId, String token) {
        repository.deleteByUserAndToken(userId, token);
    }
}
