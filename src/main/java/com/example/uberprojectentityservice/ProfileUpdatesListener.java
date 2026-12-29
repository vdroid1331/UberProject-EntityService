package com.example.uberprojectentityservice;

import com.example.contracts.AccountStatusChanged;
import com.example.contracts.RatingChanged;
import com.example.contracts.Topics;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Copies what other services decide into the profiles: averages from the review service, suspensions from the auth service. */
@Component
class ProfileUpdatesListener {

    private final ProfileService profiles;

    ProfileUpdatesListener(ProfileService profiles) {
        this.profiles = profiles;
    }

    @KafkaListener(topics = Topics.RATING_CHANGED)
    void onRatingChanged(RatingChanged event) {
        profiles.setRating(event);
    }

    @KafkaListener(topics = Topics.ACCOUNT_STATUS)
    void onAccountStatusChanged(AccountStatusChanged event) {
        profiles.setSuspended(event);
    }
}
