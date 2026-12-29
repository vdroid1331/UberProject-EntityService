package com.example.uberprojectentityservice;

import com.example.contracts.AccountStatusChanged;
import com.example.contracts.App;
import com.example.contracts.CarDetails;
import com.example.contracts.DriverApprovalStatus;
import com.example.contracts.DriverProfile;
import com.example.contracts.DriverProfileChanged;
import com.example.contracts.RatingChanged;
import com.example.contracts.RiderProfile;
import com.example.contracts.SaveDriverRequest;
import com.example.contracts.SaveRiderRequest;
import com.example.contracts.ServiceType;
import com.example.contracts.UserRegistered;
import com.example.kafkasupport.AuditLog;
import com.example.kafkasupport.Outbox;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Service
@Transactional
public class ProfileService {

    private final RiderRepository riders;
    private final DriverRepository drivers;
    private final CarRepository cars;
    private final DriverDocumentRepository documents;
    private final Outbox outbox;
    private final AuditLog audit;

    public ProfileService(RiderRepository riders, DriverRepository drivers, CarRepository cars, DriverDocumentRepository documents, Outbox outbox,
                          AuditLog audit) {
        this.riders = riders;
        this.drivers = drivers;
        this.cars = cars;
        this.documents = documents;
        this.outbox = outbox;
        this.audit = audit;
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
        Rider rider = riders.lock(id).orElseThrow(() -> notFound("Rider", id));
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
            driver.setApprovalNote(null);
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

    public DriverProfile setServices(Long id, Set<ServiceType> services) {
        Driver driver = findDriver(id);
        driver.setServices(services);
        return published(view(drivers.saveAndFlush(driver)));
    }

    public DriverProfile setApproval(Long staffId, Long id, DriverApprovalStatus status, String note) {
        Driver driver = findDriver(id);
        if (status == DriverApprovalStatus.APPROVED) {
            if (driver.getLicenseNumber() == null || !cars.existsById(id)) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "This driver has not added a licence and a car yet.");
            }
            if (documents.countByDriverIdAndExpiresOnGreaterThanEqual(id, DriverDocument.today()) < DocumentType.values().length) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "A document is missing or has expired.");
            }
        }
        audit.entry(staffId, "driver.approval", "driver:" + id).change("approvalStatus", driver.getApprovalStatus(), status).note(note).save();
        return changeApproval(driver, status, note);
    }

    /** A new document has to be checked again. */
    public DriverDocument saveDocument(DriverDocument document) {
        Driver driver = findDriver(document.getDriverId());
        DriverDocument saved = documents.saveAndFlush(document);
        if (driver.getApprovalStatus() != DriverApprovalStatus.PENDING) {
            changeApproval(driver, DriverApprovalStatus.PENDING, null);
        }
        return saved;
    }

    /** Nobody drives with an expired licence, registration or insurance. */
    @Scheduled(initialDelay = 1, fixedDelay = 60, timeUnit = TimeUnit.MINUTES)
    public void stopDriversWithExpiredDocuments() {
        for (Long id : documents.approvedDriversWithDocumentsExpiredBefore(DriverDocument.today())) {
            changeApproval(findDriver(id), DriverApprovalStatus.PENDING, "A document has expired. Please upload a new one.");
        }
    }

    private DriverProfile changeApproval(Driver driver, DriverApprovalStatus status, String note) {
        driver.setApprovalStatus(status);
        driver.setApprovalNote(note);
        return published(view(drivers.saveAndFlush(driver)));
    }

    public void setRating(RatingChanged event) {
        Double rating = event.count() == 0 ? null : event.average();
        if (event.role() == App.DRIVER) {
            drivers.lock(event.userId()).ifPresent(driver -> driver.setRating(rating));
        } else {
            riders.lock(event.userId()).ifPresent(rider -> rider.setRating(rating));
        }
    }

    public void setSuspended(AccountStatusChanged event) {
        if (event.app() == App.DRIVER) {
            drivers.lock(event.userId()).ifPresent(driver -> {
                driver.setSuspended(event.suspended());
                published(view(driver));
            });
        } else {
            riders.lock(event.userId()).ifPresent(rider -> rider.setSuspended(event.suspended()));
        }
    }

    /** The location service only matches approved drivers who are not suspended. */
    private DriverProfile published(DriverProfile profile) {
        outbox.add(DriverProfileChanged.of(profile.id(), profile.suspended() ? DriverApprovalStatus.DENIED : profile.approvalStatus(), profile.car() == null ? null : profile.car().carType(), profile.services()));
        return profile;
    }

    /** For changes. The lock keeps an approval and a new document from overwriting each other. */
    private Driver findDriver(Long id) {
        return drivers.lock(id).orElseThrow(() -> notFound("Driver", id));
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
        return new RiderProfile(rider.getId(), rider.getName(), rider.getPhoneNumber(), rider.getRating(), rider.getCreatedAt(), rider.isSuspended());
    }

    private DriverProfile view(Driver driver) {
        CarDetails car = cars.findById(driver.getId())
                .map(c -> new CarDetails(c.getPlateNumber(), c.getBrand(), c.getModel(), c.getCarType(), c.getColor()))
                .orElse(null);
        return new DriverProfile(driver.getId(), driver.getName(), driver.getPhoneNumber(), driver.getLicenseNumber(),
                driver.getApprovalStatus(), driver.getRating(), car, driver.getApprovalNote(), driver.isSuspended(),
                driver.getServices() == null ? EnumSet.allOf(ServiceType.class) : driver.getServices());
    }

    private static ResponseStatusException notFound(String what, Long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, what + " " + id + " not found");
    }
}
