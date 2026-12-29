package com.example.uberprojectentityservice;

import com.example.contracts.PageOf;
import com.example.websupport.Caller;
import com.example.websupport.TableRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** For the admin app. */
@RestController
@RequestMapping("/api/v1")
class StaffController {

    private final ProfileSearch search;

    StaffController(ProfileSearch search) {
        this.search = search;
    }

    @GetMapping("/riders")
    @PreAuthorize("hasAuthority('rider:view')")
    PageOf<ProfileSearch.RiderRow> riders(@RequestParam(required = false) String q, @RequestParam(required = false) Boolean suspended, @Valid TableRequest table) {
        return search.riders(q, suspended, table);
    }

    @GetMapping("/riders/export")
    @PreAuthorize("hasAuthority('rider:view')")
    ResponseEntity<byte[]> exportRiders(Authentication authentication, @RequestParam(required = false) String q, @RequestParam(required = false) Boolean suspended,
                                        @Valid TableRequest table) {
        return search.exportRiders(confirmed(authentication), q, suspended, table);
    }

    /** The numbers that are masked everywhere else. */
    @PostMapping("/riders/{id}/reveal")
    @PreAuthorize("hasAuthority('rider:view')")
    ProfileSearch.PersonalDetails revealRider(Authentication authentication, @PathVariable Long id, @Valid @RequestBody RevealRequest request) {
        return search.revealRider(Caller.of(authentication).id(), id, request.reason());
    }

    @GetMapping("/drivers")
    @PreAuthorize("hasAuthority('driver:view')")
    PageOf<ProfileSearch.DriverRow> drivers(ProfileSearch.DriverFilter filter, @Valid TableRequest table) {
        return search.drivers(filter, table);
    }

    @GetMapping("/drivers/export")
    @PreAuthorize("hasAuthority('driver:view')")
    ResponseEntity<byte[]> exportDrivers(Authentication authentication, ProfileSearch.DriverFilter filter, @Valid TableRequest table) {
        return search.exportDrivers(confirmed(authentication), filter, table);
    }

    @PostMapping("/drivers/{id}/reveal")
    @PreAuthorize("hasAuthority('driver:view')")
    ProfileSearch.PersonalDetails revealDriver(Authentication authentication, @PathVariable Long id, @Valid @RequestBody RevealRequest request) {
        return search.revealDriver(Caller.of(authentication).id(), id, request.reason());
    }

    private static Long confirmed(Authentication authentication) {
        Caller caller = Caller.of(authentication);
        caller.requireSecondFactor();
        return caller.id();
    }
}
