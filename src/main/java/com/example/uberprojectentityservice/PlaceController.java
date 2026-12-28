package com.example.uberprojectentityservice;

import com.example.contracts.GeoPoint;
import com.example.websupport.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** A rider's places, like "Home" and "Work". The label is the key, so saving it again replaces it. */
@RestController
@RequestMapping("/api/v1/riders/me/places")
@PreAuthorize("hasRole('RIDER')")
class PlaceController {

    private static final int MAX_PLACES = 20;

    private final SavedPlaceRepository places;
    private final RiderRepository riders;

    PlaceController(SavedPlaceRepository places, RiderRepository riders) {
        this.places = places;
        this.riders = riders;
    }

    @GetMapping
    List<PlaceView> all(Authentication caller) {
        return places.findByRiderIdOrderByLabel(Caller.of(caller).id()).stream().map(PlaceController::view).toList();
    }

    @PutMapping("/{label}")
    @Transactional
    PlaceView save(Authentication caller, @PathVariable @NotBlank @Size(max = 40) String label, @Valid @RequestBody SavePlaceRequest request) {
        Long riderId = Caller.of(caller).id();
        riders.lock(riderId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rider " + riderId + " not found"));
        SavedPlace place = places.findByRiderIdAndLabel(riderId, label).orElseGet(SavedPlace::new);
        if (place.getId() == null && places.countByRiderId(riderId) >= MAX_PLACES) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You can save up to " + MAX_PLACES + " places.");
        }
        place.setRiderId(riderId);
        place.setLabel(label);
        place.setAddress(request.address());
        place.setLatitude(request.location().latitude());
        place.setLongitude(request.location().longitude());
        return view(places.save(place));
    }

    @DeleteMapping("/{label}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void delete(Authentication caller, @PathVariable String label) {
        places.findByRiderIdAndLabel(Caller.of(caller).id(), label).ifPresent(places::delete);
    }

    private static PlaceView view(SavedPlace p) {
        return new PlaceView(p.getLabel(), p.getAddress(), new GeoPoint(p.getLatitude(), p.getLongitude()));
    }
}
