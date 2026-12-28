package com.example.uberprojectentityservice;

import com.example.contracts.Topics;
import com.example.contracts.UserRegistered;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Creates the profile for a new account. */
@Component
class UserRegisteredListener {

    private final ProfileService profiles;

    UserRegisteredListener(ProfileService profiles) {
        this.profiles = profiles;
    }

    @KafkaListener(topics = Topics.USER_REGISTERED)
    void onUserRegistered(UserRegistered event) {
        profiles.create(event);
    }
}
