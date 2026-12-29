package com.example.uberprojectentityservice;

import com.example.websupport.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** The people a rider trusts. The app offers to send them the link to a ride. This service never writes to them. */
@RestController
@RequestMapping("/api/v1/riders/me/contacts")
@PreAuthorize("hasRole('RIDER')")
class ContactController {

    private static final int MAX_CONTACTS = 5;

    public record ContactView(Long id, String name, String phoneNumber) {
    }

    public record ContactRequest(@NotBlank @Size(max = 80) String name, @NotNull @Pattern(regexp = "\\+?[0-9]{8,15}") String phoneNumber) {
    }

    private final JdbcClient db;
    private final RiderRepository riders;

    ContactController(JdbcClient db, RiderRepository riders) {
        this.db = db;
        this.riders = riders;
    }

    @GetMapping
    List<ContactView> all(Authentication caller) {
        return db.sql("select id, name, phone_number from trusted_contact where rider_id = ? order by name, id").param(Caller.of(caller).id()).query(ContactView.class).list();
    }

    /** The same number again only changes the name. */
    @PostMapping
    @Transactional
    public List<ContactView> save(Authentication caller, @Valid @RequestBody ContactRequest request) {
        Long riderId = Caller.of(caller).id();
        riders.lock(riderId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rider " + riderId + " not found"));
        if (db.sql("update trusted_contact set name = ? where rider_id = ? and phone_number = ?").params(request.name(), riderId, request.phoneNumber()).update() == 0
                && all(caller).stream().noneMatch(contact -> contact.phoneNumber().equals(request.phoneNumber()))) {
            if (all(caller).size() >= MAX_CONTACTS) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "You can save up to " + MAX_CONTACTS + " contacts.");
            }
            db.sql("insert into trusted_contact (rider_id, name, phone_number) values (?, ?, ?)").params(riderId, request.name(), request.phoneNumber()).update();
        }
        return all(caller);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(Authentication caller, @PathVariable Long id) {
        db.sql("delete from trusted_contact where id = ? and rider_id = ?").params(id, Caller.of(caller).id()).update();
    }
}
