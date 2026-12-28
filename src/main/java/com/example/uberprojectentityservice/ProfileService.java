package com.example.uberprojectentityservice;

import com.example.contracts.CarDetails;
import com.example.contracts.DriverProfile;
import com.example.contracts.RiderProfile;
import com.example.contracts.SaveDriverRequest;
import com.example.contracts.SaveRiderRequest;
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

    public ProfileService(RiderRepository riders, DriverRepository drivers, CarRepository cars) {
        this.riders = riders;
        this.drivers = drivers;
        this.cars = cars;
    }

    public RiderProfile saveRider(Long id, SaveRiderRequest request) {
        Rider rider = riders.findById(id).orElseGet(Rider::new);
        rider.setId(id);
        rider.setName(request.name());
        rider.setPhoneNumber(request.phoneNumber());
        return view(riders.saveAndFlush(rider));
    }

    @Transactional(readOnly = true)
    public RiderProfile rider(Long id) {
        return riders.findById(id).map(ProfileService::view).orElseThrow(() -> notFound("Rider", id));
    }

    public DriverProfile saveDriver(Long id, SaveDriverRequest request) {
        Driver driver = drivers.findById(id).orElseGet(Driver::new);
        driver.setId(id);
        driver.setName(request.name());
        driver.setPhoneNumber(request.phoneNumber());
        driver.setLicenseNumber(request.licenseNumber());
        if (request.aadhaarNumber() != null) {
            driver.setAadhaarNumber(request.aadhaarNumber());
        }
        driver = drivers.saveAndFlush(driver);
        if (request.car() != null) {
            saveCar(id, request.car());
        }
        return view(driver);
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
