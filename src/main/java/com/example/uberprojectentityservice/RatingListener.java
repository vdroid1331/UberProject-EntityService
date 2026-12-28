package com.example.uberprojectentityservice;

import com.example.contracts.RatingChanged;
import com.example.contracts.Topics;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Copies the averages from the review service into the profiles. */
@Component
class RatingListener {

    private final ProfileService profiles;

    RatingListener(ProfileService profiles) {
        this.profiles = profiles;
    }

    @KafkaListener(topics = Topics.RATING_CHANGED)
    void onRatingChanged(RatingChanged event) {
        profiles.setRating(event);
    }
}
