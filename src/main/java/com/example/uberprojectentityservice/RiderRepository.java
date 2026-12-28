package com.example.uberprojectentityservice;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface RiderRepository extends JpaRepository<Rider, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select x from Rider x where x.id = :id")
    Optional<Rider> lock(Long id);
}
