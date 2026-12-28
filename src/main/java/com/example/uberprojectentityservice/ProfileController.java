package com.example.uberprojectentityservice;

import com.example.contracts.DriverProfile;
import com.example.contracts.RiderProfile;
import com.example.contracts.SaveDriverRequest;
import com.example.contracts.SaveRiderRequest;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** PUT creates or updates, so callers can safely repeat it. */
@RestController
@RequestMapping("/api/v1")
public class ProfileController {

    private final ProfileService profiles;

    public ProfileController(ProfileService profiles) {
        this.profiles = profiles;
    }

    @PutMapping("/riders/{id}")
    public RiderProfile saveRider(@PathVariable Long id, @Valid @RequestBody SaveRiderRequest request) {
        return profiles.saveRider(id, request);
    }

    @GetMapping("/riders/{id}")
    public RiderProfile rider(@PathVariable Long id) {
        return profiles.rider(id);
    }

    @PutMapping("/drivers/{id}")
    public DriverProfile saveDriver(@PathVariable Long id, @Valid @RequestBody SaveDriverRequest request) {
        return profiles.saveDriver(id, request);
    }

    @GetMapping("/drivers/{id}")
    public DriverProfile driver(@PathVariable Long id) {
        return profiles.driver(id);
    }

    @ExceptionHandler
    ProblemDetail alreadyUsed(DataIntegrityViolationException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The licence or number plate is already registered.");
    }
}
