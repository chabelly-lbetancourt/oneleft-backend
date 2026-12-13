package es.upm.miw.oneleft.plans.infrastructure.seed;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The same infrastructure as {@code TestcontainersConfiguration}, but the database is called {@code plans_volume}: the
 * volume seed only writes to a database whose name ends with {@code _volume} (contract, section 2).
 */
@TestConfiguration(proxyBeanMethods = false)
class VolumeContainersConfiguration {

    static final String DATABASE = "plans_volume";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgis() {
        return new PostgreSQLContainer(DockerImageName.parse("imresamu/postgis:17-3.5")
                .asCompatibleSubstituteFor("postgres")).withDatabaseName(DATABASE);
    }

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbitmq() {
        return new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management-alpine"));
    }

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redis() {
        return new GenericContainer<>(DockerImageName.parse("redis:8-alpine")).withExposedPorts(6379);
    }
}
