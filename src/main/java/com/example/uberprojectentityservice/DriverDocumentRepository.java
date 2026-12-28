package com.example.uberprojectentityservice;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface DriverDocumentRepository extends JpaRepository<DriverDocument, Long> {

    List<DriverDocument> findByDriverIdOrderByType(Long driverId);

    Optional<DriverDocument> findByDriverIdAndType(Long driverId, DocumentType type);

    long countByDriverIdAndExpiresOnGreaterThanEqual(Long driverId, LocalDate day);

    @Query("""
            select distinct doc.driverId from DriverDocument doc join Driver d on d.id = doc.driverId
            where doc.expiresOn < :day and d.approvalStatus = com.example.contracts.DriverApprovalStatus.APPROVED""")
    List<Long> approvedDriversWithDocumentsExpiredBefore(LocalDate day);
}
