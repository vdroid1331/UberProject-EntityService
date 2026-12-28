package com.example.uberprojectentityservice;

import com.example.contracts.App;
import com.example.contracts.CarDetails;
import com.example.contracts.DriverApprovalStatus;
import com.example.contracts.DriverProfile;
import com.example.contracts.DriverProfileChanged;
import com.example.contracts.RiderProfile;
import com.example.contracts.SaveDriverRequest;
import com.example.contracts.SaveRiderRequest;
import com.example.contracts.UserRegistered;
import com.example.kafkasupport.Outbox;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class ProfileService {

    private final RiderRepository riders;
    private final DriverRepository drivers;
    private final CarRepository cars;
    private final Outbox outbox;

    public ProfileService(RiderRepository riders, DriverRepository drivers, CarRepository cars, Outbox outbox) {
        this.riders = riders;
        this.drivers = drivers;
        this.cars = cars;
        this.outbox = outbox;
    }

    /** The same event can arrive twice, so an existing profile is left alone. */
    public void create(UserRegistered event) {
        if (event.app() == App.RIDER && !riders.existsById(event.userId())) {
            Rider rider = new Rider();
            rider.setId(event.userId());
            rider.setName(event.name());
            rider.setPhoneNumber(event.phoneNumber());
            riders.save(rider);
        }
        if (event.app() == App.DRIVER && !drivers.existsById(event.userId())) {
            Driver driver = new Driver();
            driver.setId(event.userId());
            driver.setName(event.name());
            driver.setPhoneNumber(event.phoneNumber());
            drivers.save(driver);
        }
    }

    public RiderProfile saveRider(Long id, SaveRiderRequest request) {
        Rider rider = riders.findById(id).orElseThrow(() -> notFound("Rider", id));
        rider.setName(request.name());
        return view(riders.saveAndFlush(rider));
    }

    @Transactional(readOnly = true)
    public RiderProfile rider(Long id) {
        return riders.findById(id).map(ProfileService::view).orElseThrow(() -> notFound("Rider", id));
    }

    /** A different licence or car has to be approved again. */
    public DriverProfile saveDriver(Long id, SaveDriverRequest request) {
        Driver driver = findDriver(id);
        CarDetails carBefore = view(driver).car();
        boolean changed = !request.licenseNumber().equals(driver.getLicenseNumber())
                || request.car() != null && !request.car().equals(carBefore);
        if (changed) {
            driver.setApprovalStatus(DriverApprovalStatus.PENDING);
        }
        driver.setName(request.name());
        driver.setLicenseNumber(request.licenseNumber());
        if (request.aadhaarNumber() != null) {
            driver.setAadhaarNumber(request.aadhaarNumber());
        }
        driver = drivers.saveAndFlush(driver);
        if (request.car() != null) {
            saveCar(id, request.car());
        }
        return published(view(driver));
    }

    public DriverProfile setApproval(Long id, DriverApprovalStatus status) {
        Driver driver = findDriver(id);
        if (status == DriverApprovalStatus.APPROVED && (driver.getLicenseNumber() == null || !cars.existsById(id))) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "This driver has not added a licence and a car yet.");
        }
        driver.setApprovalStatus(status);
        return published(view(drivers.saveAndFlush(driver)));
    }

    /** The location service only matches approved drivers. */
    private DriverProfile published(DriverProfile profile) {
        outbox.add(DriverProfileChanged.of(profile.id(), profile.approvalStatus(), profile.car() == null ? null : profile.car().carType()));
        return profile;
    }

    private Driver findDriver(Long id) {
        return drivers.findById(id).orElseThrow(() -> notFound("Driver", id));
    }

    @Transactional(readOnly = true)
    public DriverProfile driver(Long id) {
        return drivers.findById(id).map(this::view).orElseThrow(() -> notFound("Driver", id));
    }

    private void saveCar(Long driverId, CarDetails details) {
        Car car = cars.findById(driverId).orElseGet(Car::new);
        car.setDriverId(driverId);
        car.setPlateNumber(details.plateNumber());
        car.setBrand(details.brand());
        car.setModel(details.model());
        car.setCarType(details.carType());
        car.setColor(details.color());
        cars.saveAndFlush(car);
    }

    private static RiderProfile view(Rider rider) {
        return new RiderProfile(rider.getId(), rider.getName(), rider.getPhoneNumber(), rider.getRating(), rider.getCreatedAt());
    }

    private DriverProfile view(Driver driver) {
        CarDetails car = cars.findById(driver.getId())
                .map(c -> new CarDetails(c.getPlateNumber(), c.getBrand(), c.getModel(), c.getCarType(), c.getColor()))
                .orElse(null);
        return new DriverProfile(driver.getId(), driver.getName(), driver.getPhoneNumber(), driver.getLicenseNumber(),
                driver.getApprovalStatus(), driver.getRating(), car);
    }

    private static ResponseStatusException notFound(String what, Long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, what + " " + id + " not found");
    }
}
