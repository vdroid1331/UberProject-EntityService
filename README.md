# Entity service

Profiles of riders and drivers, saved places, cars, documents, and driver approval.

Part of a ride-hailing backend built from microservices. [uber-springboot-platform](https://github.com/vdroid1331/uber-springboot-platform) has the overview, the infrastructure and the scripts that start everything.

## API

Every call needs a token, which this service checks itself. Riders and drivers are identified by the token, never by an ID in the request.

| Path | Who |
|---|---|
| `GET`, `PUT /api/v1/riders/me` | The rider |
| `GET /api/v1/riders/{id}` | Services, and staff with `rider:view` |
| `GET /api/v1/riders`, `/riders/export` | Staff with `rider:view`: search, or download as CSV |
| `POST /api/v1/riders/{id}/reveal` | Staff with `rider:view`, with a `reason`: the full numbers |
| `GET /api/v1/riders/me/places`, `PUT`, `DELETE /api/v1/riders/me/places/{label}` | The rider: up to 20 places like Home and Work |
| `GET`, `PUT /api/v1/drivers/me` | The driver |
| `GET /api/v1/drivers/{id}` | Services, and staff with `driver:view` |
| `GET /api/v1/drivers`, `/drivers/export` | Staff with `driver:view`: search, or download as CSV |
| `POST /api/v1/drivers/{id}/reveal` | Staff with `driver:view`, with a `reason`: the full numbers |
| `PUT /api/v1/drivers/{id}/approval` | Staff with `driver:approve`. A `note` is shown to the driver |
| `PUT /api/v1/drivers/me/documents/{type}` | The driver: a `file` and `expiresOn` as form data |
| `GET /api/v1/drivers/me/documents`, `.../{type}/file` | The driver |
| `GET /api/v1/drivers/{id}/documents`, `.../{type}/file` | Staff with `driver:view` |

`GET` lists for staff take `page`, `size` (up to 100), `sort` (`-createdAt` for the newest first) and filters.

Staff see phone and document numbers masked. Each look at a full number, each document download and each decision goes into the audit log.

A profile is created when the `user.registered` event arrives from Kafka. New drivers are `PENDING`, and become `PENDING` again when they change their licence, car or a document. Each change is published as `driver.profile`, which tells the location service who may go online.

`rating.changed` from the review service updates the rating in the profile. `account.status` from auth marks it as suspended, and a suspended driver cannot go online.

## Driver documents

A driver needs a licence, vehicle registration and insurance (`LICENCE`, `VEHICLE_REGISTRATION`, `INSURANCE`) before they can be approved. When one expires, an hourly job makes the driver `PENDING` again.

Files are PDF, JPEG or PNG up to 5 MB, recognised by their content. They are kept in S3-compatible storage (`STORAGE_URL`, `STORAGE_ACCESS_KEY`, `STORAGE_SECRET_KEY`) in a private bucket, and are only handed out by this service, as downloads.

API docs: `/swagger-ui.html` while it runs.

## Run

Java 25 and Docker are needed, and [UberSpringboot-Common](https://github.com/vdroid1331/UberSpringboot-Common) cloned next to this folder as `UberCommon`. It uses MySQL, Kafka and an S3-compatible storage.

```bash
./gradlew build
```

builds it and runs the tests, which start their own containers. To run it with everything else, use `scripts/start-all.sh` in the platform repo. It listens on port 7476.
