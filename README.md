# Transaction Service

Part of **darshanPay**. Processes payments and refunds, keeps the transaction history and publishes payment events. Runs on port **8082**.

To run the whole system, use the start script in [payment-processing-system](https://github.com/darshanPC25/payment-processing-system).

## In the app

This service has no pages of its own. It is behind these parts of the [darshanPay app](https://github.com/darshanPC25/payment-processing-frontend). The names and amounts are demo data.

**Paying someone** uses `POST /api/transactions`:

| Before sending | After sending |
|---|---|
| ![Review page: Send ₹770.00 to Ravi Kumar?](docs/screenshots/send-review.png) | ![Confirmation: Sent to Ravi Kumar](docs/screenshots/send-done.png) |

**Activity** uses `GET /api/transactions`. The declined payment is a `FAILED` transaction, and no money moved.

![Activity page with money in and money out columns, including one declined payment](docs/screenshots/activity.png)

**Receipts and refunds** use `GET /api/transactions/{id}` and `POST /api/transactions/{id}/refund`:

![Receipt for ₹770.00 received, with Download, Print and Refund buttons](docs/screenshots/receipt.png)

## API

Send the `Authorization: Bearer <token>` issued by account-service. Errors use the same JSON shape as account-service.

| Method | Path | Notes |
|---|---|---|
| POST | `/api/transactions` | `{ senderId, receiverId, amount, idempotencyKey }`. `senderId` must be your own account |
| GET | `/api/transactions` | Your history, newest first. `page`, `size` (max 100), `status`, `direction` (`ALL`, `SENT`, `RECEIVED`) |
| GET | `/api/transactions/summary` | Totals, and daily volume for the last 7 days |
| GET | `/api/transactions/{id}` | The sender can always see it; the receiver only once it succeeds. Otherwise 404 |
| POST | `/api/transactions/{id}/refund` | Receiver only. Returns the full amount, once |
| GET | `/health` | Public. 503 if the database is unreachable |

Answers to a payment or refund:

| Status | Meaning |
|---|---|
| 201 | Completed |
| 200 | Already completed by an earlier request; nothing moved again |
| 202 | `PENDING`: the outcome is not known yet and will be settled automatically |
| 409 | `PAYMENT_IN_PROGRESS` (retry with the same key) or `IDEMPOTENCY_KEY_REUSED` |
| 422 | Declined, for example `INSUFFICIENT_BALANCE`. Final for this key; no money moved |
| 503 | Redis is down. Nothing was charged; retry with the same key |

## How a payment works

1. Look for a finished payment with the same key (Redis first, then PostgreSQL).
2. Take the sender's Redis lock.
3. Save the transaction as `PENDING`.
4. Ask account-service to move the money, using the transaction id as the reference.
5. Save `SUCCESS` or `FAILED`. On success, the event is stored in the same commit (`outbox_events`).
6. A background job sends stored events to Kafka topic `payment-events`.

What happens when something breaks:

| Failure | Result |
|---|---|
| account-service is down or times out | Stays `PENDING`. The reconciliation job retries it (every 15s, once it is 30s old). Repeating the request is safe because the reference is the same |
| This service crashes mid-payment | Same: the reconciliation job finishes it |
| Kafka is down | Payments still work. Events wait in the database and are sent later |
| Redis is down | New payments are refused with 503 |

The debit and credit used to be two separate calls. They are now one atomic call, so a payment can no longer be debited without being credited, and no compensation step is needed. The LLD diagram in payment-processing-system still shows the older design.

## Configuration

Read from environment variables, `.env` in this folder, or `../payment-processing-system/.env`.

| Variable | Default |
|---|---|
| `TRANSACTION_DB_URL` | `jdbc:postgresql://localhost:5435/transaction_db?options=-c%20TimeZone%3DUTC` |
| `TRANSACTION_DB_USERNAME`, `TRANSACTION_DB_PASSWORD` | required |
| `JWT_SECRET` | required, same as account-service |
| `INTERNAL_API_KEY` | required, same as account-service |
| `ACCOUNT_SERVICE_URL` | `http://localhost:8081` |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` (comma-separated) |
| `TRANSACTION_SERVICE_PORT` | `8082` |

Flyway runs `src/main/resources/db/migration` at startup. Existing databases are adopted with their data.

## Run and test

Needs Java 17+.

```bash
./mvnw spring-boot:run     # Windows: .\mvnw.cmd spring-boot:run
./mvnw test                # H2 and an embedded Kafka broker, no setup needed
```

Set `TEST_REDIS_PORT` to include the Redis lock test. Set `TEST_TRANSACTION_DB_URL`, `TEST_TRANSACTION_DB_USERNAME` and `TEST_TRANSACTION_DB_PASSWORD` to test on an **empty** PostgreSQL database.
