package com.example.uberprojectentityservice;

import com.example.contracts.DriverApprovalRequest;
import com.example.contracts.DriverProfile;
import com.example.contracts.RiderProfile;
import com.example.contracts.SaveDriverRequest;
import com.example.contracts.SaveRiderRequest;
import com.example.websupport.Caller;
import com.example.websupport.Masks;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Riders and drivers only reach their own profile, under {@code /me}. Staff see phone and licence numbers masked. */
@RestController
@RequestMapping("/api/v1")
public class ProfileController {

    private final ProfileService profiles;

    public ProfileController(ProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping("/riders/me")
    @PreAuthorize("hasRole('RIDER')")
    public RiderProfile myRiderProfile(Authentication caller) {
        return profiles.rider(Caller.of(caller).id());
    }

    @PutMapping("/riders/me")
    @PreAuthorize("hasRole('RIDER')")
    public RiderProfile saveMyRiderProfile(Authentication caller, @Valid @RequestBody SaveRiderRequest request) {
        return profiles.saveRider(Caller.of(caller).id(), request);
    }

    @GetMapping("/riders/{id}")
    @PreAuthorize("hasRole('SERVICE') or hasAuthority('rider:view')")
    public RiderProfile rider(Authentication caller, @PathVariable Long id) {
        RiderProfile rider = profiles.rider(id);
        return isService(caller) ? rider
                : new RiderProfile(id, rider.name(), Masks.mask(rider.phoneNumber()), rider.rating(), rider.createdAt(), rider.suspended());
    }

    @GetMapping("/drivers/me")
    @PreAuthorize("hasRole('DRIVER')")
    public DriverProfile myDriverProfile(Authentication caller) {
        return profiles.driver(Caller.of(caller).id());
    }

    @PutMapping("/drivers/me")
    @PreAuthorize("hasRole('DRIVER')")
    public DriverProfile saveMyDriverProfile(Authentication caller, @Valid @RequestBody SaveDriverRequest request) {
        return profiles.saveDriver(Caller.of(caller).id(), request);
    }

    /** What the driver wants to drive. It needs no new approval. */
    @PutMapping("/drivers/me/services")
    @PreAuthorize("hasRole('DRIVER')")
    public DriverProfile saveMyServices(Authentication caller, @Valid @RequestBody ServicesRequest request) {
        return profiles.setServices(Caller.of(caller).id(), request.services());
    }

    @GetMapping("/drivers/{id}")
    @PreAuthorize("hasRole('SERVICE') or hasAuthority('driver:view')")
    public DriverProfile driver(Authentication caller, @PathVariable Long id) {
        return isService(caller) ? profiles.driver(id) : masked(profiles.driver(id));
    }

    @PutMapping("/drivers/{id}/approval")
    @PreAuthorize("hasAuthority('driver:approve')")
    public DriverProfile approveDriver(Authentication caller, @PathVariable Long id, @Valid @RequestBody DriverApprovalRequest request) {
        return masked(profiles.setApproval(Caller.of(caller).id(), id, request.status(), request.note()));
    }

    private static boolean isService(Authentication caller) {
        return Caller.of(caller).has("ROLE_SERVICE");
    }

    private static DriverProfile masked(DriverProfile d) {
        return new DriverProfile(d.id(), d.name(), Masks.mask(d.phoneNumber()), Masks.mask(d.licenseNumber()), d.approvalStatus(), d.rating(), d.car(),
                d.approvalNote(), d.suspended(), d.services());
    }

    @ExceptionHandler
    ProblemDetail alreadyUsed(DataIntegrityViolationException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The licence or number plate is already registered.");
    }
}
