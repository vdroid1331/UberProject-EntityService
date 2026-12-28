package com.example.uberprojectentityservice;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SavedPlaceRepository extends JpaRepository<SavedPlace, Long> {

    List<SavedPlace> findByRiderIdOrderByLabel(Long riderId);

    Optional<SavedPlace> findByRiderIdAndLabel(Long riderId, String label);

    long countByRiderId(Long riderId);
}
