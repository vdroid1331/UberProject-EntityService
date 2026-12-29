package com.example.uberprojectentityservice;

import com.example.contracts.BusinessMembership;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** For other services. The gateway does not route here. */
@RestController
@PreAuthorize("hasRole('SERVICE')")
class InternalController {

    private final Businesses businesses;

    InternalController(Businesses businesses) {
        this.businesses = businesses;
    }

    @GetMapping("/internal/riders/{id}/business")
    BusinessMembership business(@PathVariable Long id) {
        return businesses.membershipForBooking(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rider " + id + " belongs to no company"));
    }
}
