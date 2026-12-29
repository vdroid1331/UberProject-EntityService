package com.example.uberprojectentityservice;

import com.example.contracts.CarType;
import com.example.contracts.DriverApprovalStatus;
import com.example.contracts.DriverProfile;
import com.example.contracts.PageOf;
import com.example.kafkasupport.AuditLog;
import com.example.websupport.Masks;
import com.example.websupport.TableQuery;
import com.example.websupport.TableRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** The lists of riders and drivers for staff, and the few ways to see more than a masked number. All of those are logged. */
@Service
class ProfileSearch {

    record RiderRow(Long id, String name, String phoneNumber, Double rating, boolean suspended, Instant createdAt) {

        RiderRow {
            phoneNumber = Masks.mask(phoneNumber);
        }
    }

    /** @param documents how many are there and valid */
    record DriverRow(Long id, String name, String phoneNumber, DriverApprovalStatus approvalStatus, boolean suspended, Double rating, String plateNumber,
                     CarType carType, int documents, Instant createdAt) {

        DriverRow {
            phoneNumber = Masks.mask(phoneNumber);
        }
    }

    /** @param ready everything that an approval needs is there */
    record DriverFilter(String q, DriverApprovalStatus status, Boolean suspended, Boolean ready) {
    }

    record PersonalDetails(String phoneNumber, String licenseNumber) {
    }

    private static final String VALID_DOCUMENTS = "(select count(*) from driver_document f where f.driver_id = d.id and f.expires_on >= curdate())";

    private final JdbcClient db;
    private final AuditLog audit;
    private final ProfileService profiles;

    ProfileSearch(JdbcClient db, AuditLog audit, ProfileService profiles) {
        this.db = db;
        this.audit = audit;
        this.profiles = profiles;
    }

    PageOf<RiderRow> riders(String q, Boolean suspended, TableRequest table) {
        return riderQuery(q, suspended).page(db, table);
    }

    PageOf<DriverRow> drivers(DriverFilter filter, TableRequest table) {
        return driverQuery(filter).page(db, table);
    }

    @Transactional
    public ResponseEntity<byte[]> exportRiders(Long staffId, String q, Boolean suspended, TableRequest table) {
        audit.entry(staffId, "rider.export", "riders").save();
        return riderQuery(q, suspended).csv(db, table, "riders");
    }

    @Transactional
    public ResponseEntity<byte[]> exportDrivers(Long staffId, DriverFilter filter, TableRequest table) {
        audit.entry(staffId, "driver.export", "drivers").save();
        return driverQuery(filter).csv(db, table, "drivers");
    }

    @Transactional
    public PersonalDetails revealRider(Long staffId, Long id, String reason) {
        PersonalDetails details = new PersonalDetails(profiles.rider(id).phoneNumber(), null);
        audit.entry(staffId, "rider.reveal", "rider:" + id).note(reason).save();
        return details;
    }

    @Transactional
    public PersonalDetails revealDriver(Long staffId, Long id, String reason) {
        DriverProfile driver = profiles.driver(id);
        audit.entry(staffId, "driver.reveal", "driver:" + id).note(reason).save();
        return new PersonalDetails(driver.phoneNumber(), driver.licenseNumber());
    }

    @Transactional
    public void documentOpened(Long staffId, Long driverId, DocumentType type) {
        audit.entry(staffId, "driver.document", "driver:" + driverId).note(type.name()).save();
    }

    /** A phone number has to be complete. Otherwise the masked digits could be found out one by one. */
    private static TableQuery<RiderRow> riderQuery(String q, Boolean suspended) {
        return TableQuery.of(RiderRow.class, "select id, name, phone_number, rating, suspended, created_at from rider", "id")
                .where("id = ? or name like ? or phone_number = ?", TableQuery.id(q), TableQuery.contains(q), phone(q))
                .where("suspended = ?", suspended)
                .sortable("id", "id").sortable("name", "name").sortable("rating", "rating").sortable("createdAt", "created_at");
    }

    private static TableQuery<DriverRow> driverQuery(DriverFilter filter) {
        String q = filter.q();
        return TableQuery.of(DriverRow.class, """
                        select d.id, d.name, d.phone_number, d.approval_status, d.suspended, d.rating, c.plate_number, c.car_type, d.created_at,
                               %s as documents from driver d left join car c on c.driver_id = d.id""".formatted(VALID_DOCUMENTS), "d.id")
                .where("d.id = ? or d.name like ? or c.plate_number like ? or d.phone_number = ?", TableQuery.id(q), TableQuery.contains(q), TableQuery.contains(q), phone(q))
                .where("d.approval_status = ?", filter.status()).where("d.suspended = ?", filter.suspended())
                .where("(d.license_number is not null and c.driver_id is not null and " + VALID_DOCUMENTS + " = " + DocumentType.values().length + ") = ?", filter.ready())
                .sortable("id", "d.id").sortable("name", "d.name").sortable("rating", "d.rating").sortable("createdAt", "d.created_at");
    }

    private static String phone(String q) {
        return q == null ? null : q.replaceAll("[\\s-]", "").replaceFirst("^$", "-");
    }
}
