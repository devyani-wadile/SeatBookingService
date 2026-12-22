# Seat Booking Service

A REST API for browsing events and booking numbered seats. Its main job is to guarantee that a seat is never sold twice, even when many customers ask for it at the same moment.

- Books up to 10 seats at once: either all of them or none
- Prevents double booking with row locks and a database unique key
- Lets customers view and cancel a booking with a secret code, with no account needed
- Reports errors as [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem responses

## Technology

| Area | Choice |
| --- | --- |
| Language | Java 21 |
| Framework | Spring Boot 4.2 (Web MVC, Data JPA, Validation) |
| Database | MySQL 8.0 |
| Migrations | Flyway |
| Build | Maven, through the included wrapper |
| Tests | JUnit, AssertJ, Mockito, MockMvc |

## Architecture

```text
HTTP -> web (controllers, error handling)
     -> service (rules, transactions)
     -> repository (Spring Data JPA)
     -> MySQL (schema owned by Flyway)
```

| Table | Holds |
| --- | --- |
| `events` | Name, venue and start time |
| `seats` | The numbered seats of an event, with their current price |
| `bookings` | The customer, the status and a hash of the cancellation code |
| `booking_seats` | The seats in each booking, with the price paid |

### How double booking is prevented

1. Booking and cancelling lock the seat rows in id order, so overlapping requests wait for each other instead of deadlocking.
2. The event is read, with a shared lock, only after the seats are locked. An event that starts or is moved during the wait is noticed.
3. The unique key `(seat_id, active)` on `booking_seats` has the final say. `active` becomes `NULL` on cancellation, so the seat can be booked again and the history is kept.
4. A request that waits more than 5 seconds for a lock gets `503` with a `Retry-After` header, and nothing is changed.

## Getting started

You need JDK 21 and MySQL 8.0.

### 1. Create the database

Run this as a MySQL administrator, with your own password:

```sql
CREATE DATABASE seat_booking CHARACTER SET utf8mb4;
CREATE USER 'seat_booking_app'@'localhost' IDENTIFIED BY 'choose-a-password';
GRANT ALL PRIVILEGES ON seat_booking.* TO 'seat_booking_app'@'localhost';
```

Flyway creates the tables when the application first starts.

### 2. Set the environment variables

| Variable | Required | Meaning |
| --- | --- | --- |
| `DB_USERNAME` | Yes | MySQL user |
| `DB_PASSWORD` | Yes | MySQL password |
| `DB_URL` | Only with the `prod` profile | JDBC URL. Default: `jdbc:mysql://localhost:3306/seat_booking` |

PowerShell, for the current window:

```powershell
$env:DB_USERNAME = "seat_booking_app"
$env:DB_PASSWORD = "choose-a-password"
```

Bash:

```bash
export DB_USERNAME=seat_booking_app
export DB_PASSWORD=choose-a-password
```

Never commit real credentials.

### 3. Run

```powershell
.\mvnw spring-boot:run
```

On Linux or macOS, use `./mvnw`. The API is then at `http://localhost:8080`.

### 4. Add an event

No endpoint creates events, so add them with SQL:

```sql
USE seat_booking;
INSERT INTO events (name, venue, starts_at) VALUES ('Concert', 'Main Hall', '2030-01-01 19:30:00');
SET @event = LAST_INSERT_ID();
INSERT INTO seats (event_id, row_label, seat_number, price)
VALUES (@event, 'A', 1, 75.50), (@event, 'A', 2, 50.00);
```

## API

| Method | Path | Purpose | Success |
| --- | --- | --- | --- |
| `GET` | `/api/events?page=0&size=20` | List upcoming events, soonest first | `200` |
| `GET` | `/api/events/{eventId}` | Show an event | `200` |
| `GET` | `/api/events/{eventId}/available-seats` | List the seats that can be booked | `200` |
| `POST` | `/api/bookings` | Book seats | `201` |
| `GET` | `/api/bookings/{bookingId}` | Show a booking | `200` |
| `POST` | `/api/bookings/{bookingId}/cancel` | Cancel a booking | `204` |

`page` runs from 0 to 10000 and `size` from 1 to 100. The ids below are examples.

### List events

`GET /api/events`

```json
{
  "events": [
    { "eventId": 1, "name": "Concert", "venue": "Main Hall", "startsAt": "2030-01-01T19:30:00" }
  ],
  "hasMore": false
}
```

### List available seats

`GET /api/events/1/available-seats`

```json
[
  { "seatId": 10, "rowLabel": "A", "seatNumber": 1, "price": 75.50 }
]
```

### Book seats

`POST /api/bookings`

```json
{
  "eventId": 1,
  "customerName": "Asha",
  "customerEmail": "asha@example.com",
  "seatIds": [10]
}
```

Response, `201 Created`:

```json
{ "bookingId": 5, "cancellationCode": "<code>" }
```

The code is shown only once, because only its hash is stored. The customer needs it to view or cancel the booking.

### Show a booking

`GET /api/bookings/5` with the header `Cancellation-Code: <code>`

```json
{
  "bookingId": 5,
  "status": "CONFIRMED",
  "event": { "eventId": 1, "name": "Concert", "venue": "Main Hall", "startsAt": "2030-01-01T19:30:00" },
  "customerName": "Asha",
  "customerEmail": "asha@example.com",
  "createdAt": "2029-12-01T09:00:00",
  "seats": [
    { "seatId": 10, "rowLabel": "A", "seatNumber": 1, "pricePaid": 75.50 }
  ]
}
```

### Cancel a booking

`POST /api/bookings/5/cancel`

```json
{ "cancellationCode": "<code>" }
```

The response is `204 No Content`. Repeating the request is harmless.

### Errors

| Status | When |
| --- | --- |
| `400` | The request is malformed or invalid. For invalid fields, `errors` names each one |
| `404` | The event or seat does not exist, or no booking matches the id and code |
| `409` | A seat is already booked, or the event has started |
| `503` | The seats are in high demand. Try again after the `Retry-After` delay |

```json
{
  "status": 409,
  "title": "Conflict",
  "detail": "One or more of the selected seats are already booked",
  "instance": "/api/bookings"
}
```

## Testing

Set `DB_USERNAME` and `DB_PASSWORD`, then run:

```powershell
.\mvnw clean verify
```

The tests use the real MySQL database `seat_booking`, not an in-memory substitute, because the locking behaviour being tested is MySQL's own. Most tests roll back. The concurrency tests must commit, so they delete the rows they created. Use a development database, never production.

The controller tests need no database:

```powershell
.\mvnw test "-Dtest=*ControllerTests"
```

## Deployment

Build with `.\mvnw clean verify`, then run the JAR on Java 21 with the `prod` profile:

```bash
java -jar target/seat-booking-service-0.0.1-SNAPSHOT.jar
```

| Variable | Required | Example or default |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | Yes | `prod` |
| `DB_URL` | Yes | `jdbc:mysql://db.example.com:3306/seat_booking?sslMode=REQUIRED` |
| `DB_USERNAME` | Yes | A user with rights on this database only |
| `DB_PASSWORD` | Yes | Store it in the host's secret settings |
| `PORT` | No | `8080` |
| `DB_POOL_SIZE` | No | `10` connections per instance |
| `TZ` | See below | `Asia/Kolkata` |

- **Time zone:** event times are stored without a zone and compared with the server's clock. Set `TZ` to the zone the events are entered in. Most hosts default to UTC, which would close bookings at the wrong time.
- **HTTPS:** let the host or a reverse proxy provide it. Cancellation codes and personal details must not travel over plain HTTP.
- **Database TLS:** `sslMode=REQUIRED` encrypts the connection. `VERIFY_IDENTITY` also checks the server's certificate, and is better where the provider supports it.
- **Migrations:** Flyway runs at startup, so the database user must be able to create and alter tables. Never edit a migration that has been applied; add a new one.

## Known limitations

- There is no user login and no admin API. Events and seats are added with SQL.
- There is no rate limiting, so put a public deployment behind a proxy or gateway that provides it.
- A lost cancellation code cannot be recovered, and no emails are sent.
- Payments are not handled. A booking is confirmed immediately.
- Booking requests have no idempotency key. If a response is lost, retrying gets `409` and the customer never sees the code.
- All events share one time zone, the server's.
- The available seats are returned in a single list, without paging.
- There is no dedicated health endpoint. `GET /api/events` can serve as a check that includes the database.
