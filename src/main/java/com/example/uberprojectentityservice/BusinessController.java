package com.example.uberprojectentityservice;

import com.example.contracts.PageOf;
import com.example.websupport.Caller;
import com.example.websupport.TableRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** A rider only reaches their own company, under {@code /me}. */
@RestController
@RequestMapping("/api/v1/businesses")
class BusinessController {

    public record JoinRequest(@NotBlank @Size(max = 64) String token) {
    }

    /** @param monthlyLimitPaise empty without a limit */
    public record MemberRequest(@NotNull Businesses.Role role, @PositiveOrZero Long monthlyLimitPaise) {
    }

    public record StatusRequest(@NotNull Businesses.Status status, @Size(max = 255) String note) {
    }

    private final Businesses businesses;

    BusinessController(Businesses businesses) {
        this.businesses = businesses;
    }

    /** Without content for riders who belong to none. */
    @GetMapping("/me")
    @PreAuthorize("hasRole('RIDER')")
    ResponseEntity<Businesses.Mine> mine(Authentication caller) {
        return businesses.of(Caller.of(caller).id()).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('RIDER')")
    Businesses.Mine create(Authentication caller, @Valid @RequestBody Businesses.Details details) {
        return businesses.create(Caller.of(caller).id(), details);
    }

    @PutMapping("/me")
    @PreAuthorize("hasRole('RIDER')")
    Businesses.Mine change(Authentication caller, @Valid @RequestBody Businesses.Details details) {
        return businesses.change(Caller.of(caller).id(), details);
    }

    @PostMapping("/join")
    @PreAuthorize("hasRole('RIDER')")
    Businesses.Mine join(Authentication caller, @Valid @RequestBody JoinRequest request) {
        return businesses.join(Caller.of(caller).id(), request.token());
    }

    @PostMapping("/me/invite")
    @PreAuthorize("hasRole('RIDER')")
    Businesses.Invite invite(Authentication caller) {
        return businesses.invite(Caller.of(caller).id());
    }

    @GetMapping("/me/members")
    @PreAuthorize("hasRole('RIDER')")
    List<Businesses.Member> members(Authentication caller) {
        return businesses.members(Caller.of(caller).id());
    }

    @PutMapping("/me/members/{riderId}")
    @PreAuthorize("hasRole('RIDER')")
    List<Businesses.Member> changeMember(Authentication caller, @PathVariable Long riderId, @Valid @RequestBody MemberRequest request) {
        return businesses.changeMember(Caller.of(caller).id(), riderId, request.role(), request.monthlyLimitPaise());
    }

    /** With the caller's own ID it means leaving. */
    @DeleteMapping("/me/members/{riderId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('RIDER')")
    void removeMember(Authentication caller, @PathVariable Long riderId) {
        businesses.remove(Caller.of(caller).id(), riderId);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('rider:view')")
    PageOf<Businesses.BusinessRow> all(@RequestParam(required = false) String q, @RequestParam(required = false) Businesses.Status status, @Valid TableRequest table) {
        return businesses.search(q, status, table);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('rider:view')")
    Businesses.BusinessDetails details(@PathVariable Long id) {
        return businesses.details(id);
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('rider:manage')")
    Businesses.BusinessDetails setStatus(Authentication caller, @PathVariable Long id, @Valid @RequestBody StatusRequest request) {
        return businesses.setStatus(Caller.of(caller).id(), id, request.status(), request.note());
    }
}
