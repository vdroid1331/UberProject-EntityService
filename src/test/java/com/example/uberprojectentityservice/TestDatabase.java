package com.example.uberprojectentityservice;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.mysql.MySQLContainer;

@TestConfiguration(proxyBeanMethods = false)
public class TestDatabase {

    @Bean
    @ServiceConnection
    MySQLContainer mysql() {
        return new MySQLContainer("mysql:9.7");
    }

    @Bean
    GenericContainer<?> storage() {
        return new GenericContainer<>("chrislusf/seaweedfs:4.59").withCommand("server", "-s3", "-dir=/data", "-master.telemetry=false").withExposedPorts(8333)
                .withEnv("AWS_ACCESS_KEY_ID", "test").withEnv("AWS_SECRET_ACCESS_KEY", "test-only-storage-secret")
                .waitingFor(Wait.forHttp("/").forStatusCode(403));
    }

    @Bean
    DynamicPropertyRegistrar storageUrl(GenericContainer<?> storage) {
        return registry -> registry.add("storage.url", () -> "http://" + storage.getHost() + ":" + storage.getMappedPort(8333));
    }
}
