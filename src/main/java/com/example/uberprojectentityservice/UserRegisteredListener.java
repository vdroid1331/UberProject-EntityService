package com.example.uberprojectentityservice;

import com.example.contracts.UserRegistered;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Creates the profile for a new account. */
@Configuration
class UserRegisteredListener {

    private final ProfileService profiles;
    private final JsonMapper json;

    UserRegisteredListener(ProfileService profiles, JsonMapper json) {
        this.profiles = profiles;
        this.json = json;
    }

    @KafkaListener(topics = UserRegistered.TOPIC)
    void onUserRegistered(String message) {
        profiles.create(json.readValue(message, UserRegistered.class));
    }

    /** Keeps trying while the database is down, so no signup is lost. Only an unreadable message is skipped. */
    @Bean
    static DefaultErrorHandler kafkaErrorHandler() {
        DefaultErrorHandler handler = new DefaultErrorHandler(new FixedBackOff(1000, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.addNotRetryableExceptions(JacksonException.class);
        return handler;
    }
}
