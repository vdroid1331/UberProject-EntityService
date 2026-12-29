package com.example.uberprojectentityservice;

import com.example.contracts.BusinessChanged;
import com.example.contracts.BusinessMembership;
import com.example.contracts.CurrencyCode;
import com.example.contracts.PageOf;
import com.example.kafkasupport.AuditLog;
import com.example.kafkasupport.Outbox;
import com.example.websupport.TableQuery;
import com.example.websupport.TableRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Companies that pay for the rides of their people. A rider asks for an account, staff approve it, and its admins invite the others.
 * Every change locks the company first, so that it never loses its last admin.
 */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class Businesses {

    enum Status {
        PENDING,
        ACTIVE,
        SUSPENDED
    }

    enum Role {
        ADMIN,
        MEMBER
    }

    private static final Duration INVITE_VALID = Duration.ofDays(7);
    private static final int MAX_MEMBERS = 500;

    /** @param currency of its invoices and of the rides it pays for. Only counts for a new company, because it cannot change later. Rupees if empty */
    public record Details(@NotBlank @Size(max = 120) String name,
                          @Pattern(regexp = "[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]", message = "must be a GST number") String gstin,
                          @NotBlank @Size(max = 255) String billingAddress, CurrencyCode currency) {
    }

    /** @param statusNote why staff suspended it */
    public record Business(Long id, String name, String gstin, String billingAddress, Status status, String statusNote, int revision, Instant createdAt, CurrencyCode currency) {
    }

    /** @param monthlyLimitPaise empty without a limit */
    public record Member(Long riderId, String name, Role role, Long monthlyLimitPaise, Instant joinedAt) {
    }

    /** What a rider sees of their own company. */
    public record Mine(Business business, Role role, Long monthlyLimitPaise) {
    }

    /** @param token only shown now. The database has its hash */
    public record Invite(String token, Instant expiresAt) {
    }

    public record BusinessRow(Long id, String name, String gstin, Status status, int members, Instant createdAt, CurrencyCode currency) {
    }

    private record Membership(Long businessId, Role role, Long monthlyLimitPaise) {
    }

    private static final String BUSINESS = "select id, name, gstin, billing_address, status, status_note, revision, created_at, currency from business where id = ?";

    private final JdbcClient db;
    private final Outbox outbox;
    private final AuditLog audit;
    private final RiderRepository riders;
    private final SecureRandom random = new SecureRandom();

    Businesses(JdbcClient db, Outbox outbox, AuditLog audit, RiderRepository riders) {
        this.db = db;
        this.outbox = outbox;
        this.audit = audit;
        this.riders = riders;
    }

    private Optional<Membership> membership(Long riderId) {
        return db.sql("select business_id, role, monthly_limit_paise from business_member where rider_id = ?").param(riderId).query(TableQuery.rows(Membership.class)).optional();
    }

    public Optional<Mine> of(Long riderId) {
        return membership(riderId).map(m -> new Mine(business(m.businessId()), m.role(), m.monthlyLimitPaise()));
    }

    /** For the booking service. */
    public Optional<BusinessMembership> membershipForBooking(Long riderId) {
        return of(riderId).map(mine -> new BusinessMembership(mine.business().id(), mine.business().name(), mine.business().status() == Status.ACTIVE, mine.monthlyLimitPaise(), mine.business().currency()));
    }

    private Business business(Long id) {
        return db.sql(BUSINESS).param(id).query(TableQuery.rows(Business.class)).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Company " + id + " not found"));
    }

    public Mine create(Long riderId, Details details) {
        requireNoCompany(riderId);
        KeyHolder key = new GeneratedKeyHolder();
        db.sql("insert into business (name, gstin, billing_address, currency, created_at) values (?, ?, ?, ?, utc_timestamp(6))")
                .params(details.name(), details.gstin(), details.billingAddress(), (details.currency() == null ? CurrencyCode.INR : details.currency()).name()).update(key);
        Long id = key.getKey().longValue();
        add(id, riderId, Role.ADMIN);
        publish(id);
        return of(riderId).orElseThrow();
    }

    private void requireNoCompany(Long riderId) {
        riders.lock(riderId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rider " + riderId + " not found"));
        if (membership(riderId).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already belong to a company. Leave it first.");
        }
    }

    private void add(Long businessId, Long riderId, Role role) {
        db.sql("insert into business_member (rider_id, business_id, role, joined_at) values (?, ?, ?, utc_timestamp(6))").params(riderId, businessId, role.name()).update();
    }

    /** The company of its admin, locked. */
    private Long administeredBy(Long riderId) {
        Long id = membership(riderId).map(Membership::businessId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "You do not belong to a company."));
        lock(id);
        if (!hasRole(id, riderId, Role.ADMIN)) { // read again, because it may have changed before the lock
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins of the company can do this.");
        }
        return id;
    }

    private void lock(Long id) {
        db.sql("select id from business where id = ? for update").param(id).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Company " + id + " not found"));
    }

    private boolean hasRole(Long businessId, Long riderId, Role role) {
        return db.sql("select count(*) from business_member where business_id = ? and rider_id = ? and role = ? for share").params(businessId, riderId, role.name()).query(Long.class).single() == 1;
    }

    public Mine change(Long adminId, Details details) {
        Long id = administeredBy(adminId);
        db.sql("update business set name = ?, gstin = ?, billing_address = ? where id = ?").params(details.name(), details.gstin(), details.billingAddress(), id).update();
        publish(id);
        return of(adminId).orElseThrow();
    }

    public List<Member> members(Long adminId) {
        return membersOf(administeredBy(adminId));
    }

    List<Member> membersOf(Long businessId) {
        return db.sql("""
                select m.rider_id, r.name, m.role, m.monthly_limit_paise, m.joined_at from business_member m join rider r on r.id = m.rider_id
                where m.business_id = ? order by m.role, r.name, m.rider_id""").param(businessId).query(TableQuery.rows(Member.class)).list();
    }

    /** Anyone with the link can join for a week. A new one makes the old one useless. */
    public Invite invite(Long adminId) {
        Long id = administeredBy(adminId);
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = Instant.now().plus(INVITE_VALID);
        db.sql("update business set invite_hash = ?, invite_expires_at = ? where id = ?").params(hash(token), LocalDateTime.ofInstant(expiresAt, ZoneOffset.UTC), id).update();
        return new Invite(token, expiresAt);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public Mine join(Long riderId, String token) {
        requireNoCompany(riderId);
        Long id = db.sql("select id from business where invite_hash = ? and invite_expires_at > utc_timestamp(6) for update").param(hash(token)).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This invitation is no longer valid."));
        if (membersOf(id).size() >= MAX_MEMBERS) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This company has too many members.");
        }
        add(id, riderId, Role.MEMBER);
        return of(riderId).orElseThrow();
    }

    public List<Member> changeMember(Long adminId, Long riderId, Role role, Long monthlyLimitPaise) {
        Long id = administeredBy(adminId);
        requireMember(id, riderId);
        if (role != Role.ADMIN) {
            requireOtherAdmin(id, riderId);
        }
        db.sql("update business_member set role = ?, monthly_limit_paise = ? where rider_id = ?").params(role.name(), monthlyLimitPaise, riderId).update();
        publish(id);
        return membersOf(id);
    }

    /** Admins remove anyone, and everyone can leave. */
    public void remove(Long callerId, Long riderId) {
        Long id;
        if (callerId.equals(riderId)) {
            id = membership(riderId).map(Membership::businessId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "You do not belong to a company."));
            lock(id);
        } else {
            id = administeredBy(callerId);
        }
        requireMember(id, riderId);
        requireOtherAdmin(id, riderId);
        db.sql("delete from business_member where rider_id = ? and business_id = ?").params(riderId, id).update();
        publish(id);
    }

    private void requireMember(Long businessId, Long riderId) {
        if (!hasRole(businessId, riderId, Role.ADMIN) && !hasRole(businessId, riderId, Role.MEMBER)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Rider " + riderId + " does not belong to this company.");
        }
    }

    private void requireOtherAdmin(Long businessId, Long riderId) {
        if (db.sql("select count(*) from business_member where business_id = ? and role = 'ADMIN' and rider_id <> ? for share").params(businessId, riderId).query(Long.class).single() == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A company needs at least one admin.");
        }
    }

    // ---- staff

    @Transactional(readOnly = true)
    public PageOf<BusinessRow> search(String q, Status status, TableRequest table) {
        return TableQuery.of(BusinessRow.class, """
                        select b.id, b.name, b.gstin, b.status, (select count(*) from business_member m where m.business_id = b.id) as members, b.created_at, b.currency
                        from business b""", "b.id")
                .where("b.id = ? or b.name like ? or b.gstin = ?", TableQuery.id(q), TableQuery.contains(q), q)
                .where("b.status = ?", status)
                .sortable("id", "b.id").sortable("name", "b.name").sortable("createdAt", "b.created_at").page(db, table);
    }

    public record BusinessDetails(Business business, List<Member> members) {
    }

    @Transactional(readOnly = true)
    public BusinessDetails details(Long id) {
        return new BusinessDetails(business(id), membersOf(id));
    }

    public BusinessDetails setStatus(Long staffId, Long id, Status status, String note) {
        lock(id);
        Business before = business(id);
        db.sql("update business set status = ?, status_note = ? where id = ?").params(status.name(), note, id).update();
        audit.entry(staffId, "business.status", "business:" + id).change("status", before.status(), status).note(note).save();
        return details(id);
    }

    /** For the invoices of the payment service. */
    private void publish(Long id) {
        db.sql("update business set revision = revision + 1 where id = ?").param(id).update();
        Business b = business(id);
        outbox.add(BusinessChanged.of(id, b.name(), b.gstin(), b.billingAddress(),
                membersOf(id).stream().filter(m -> m.role() == Role.ADMIN).map(Member::riderId).toList(), b.revision(), b.currency()));
    }
}
