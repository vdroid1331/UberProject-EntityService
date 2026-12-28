# Entity service

Profiles of riders and drivers, their cars, and driver approval.

Part of a ride-hailing backend built from microservices. [uber-springboot-platform](https://github.com/vdroid1331/uber-springboot-platform) has the overview, the infrastructure and the scripts that start everything.

## API

Every call needs a token, which this service checks itself. Riders and drivers are identified by the token, never by an ID in the request.

| Path | Who |
|---|---|
| `GET`, `PUT /api/v1/riders/me` | The rider |
| `GET /api/v1/riders/{id}` | Services, and staff with `rider:view` |
| `GET`, `PUT /api/v1/drivers/me` | The driver |
| `GET /api/v1/drivers/{id}` | Services, and staff with `driver:view` |
| `PUT /api/v1/drivers/{id}/approval` | Staff with `driver:approve` |

A profile is created when the `user.registered` event arrives from Kafka. New drivers are `PENDING`, and become `PENDING` again when they change their licence or car. Each change is published as `driver.profile`, which tells the location service who may go online.

API docs: `/swagger-ui.html` while it runs.

## Run

Java 25 and Docker are needed, and [UberSpringboot-Common](https://github.com/vdroid1331/UberSpringboot-Common) cloned next to this folder as `UberCommon`. It uses MySQL and Kafka.

```bash
./gradlew build
```

builds it and runs the tests, which start their own containers. To run it with everything else, use `scripts/start-all.sh` in the platform repo. It listens on port 7476.
