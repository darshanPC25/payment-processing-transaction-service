# Transaction Service

Part of the [Distributed Payment Processing System](https://github.com/darshanPC25/payment-processing-system).

The Transaction Service is the core of the payment platform. It handles all money movements between accounts with production-grade reliability — idempotency guarantees, distributed locking to prevent double spending, atomic debit/credit operations, and event-driven notifications via Kafka.

---

## Table of Contents

- [Responsibilities](#responsibilities)
- [Architecture](#architecture)
- [Tech Stack](#tech-stack)
- [Project Structure](#project-structure)
- [Payment Processing Pipeline](#payment-processing-pipeline)
- [API Reference](#api-reference)
- [Core Engineering Concepts](#core-engineering-concepts)
- [Running Locally](#running-locally)
- [Environment Variables](#environment-variables)

---

## Responsibilities

- Process payments between two accounts atomically
- Enforce idempotency — same payment request never processes twice
- Prevent double spending using Redis distributed locks
- Persist all transaction records with full status tracking (PENDING → SUCCESS / FAILED)
- Publish payment events to Kafka after successful transactions
- Communicate with Account Service for balance operations

---

## Architecture

![Transaction Service LLD](https://github.com/darshanPC25/payment-processing-system/blob/main/docs/LLD-transection-service.png)

```
Payment Request
  └── JWT Filter
        └── Idempotency Check (Redis → Postgres fallback)
              └── Distributed Lock (Redis)
                    ├── Debit Sender (Account Service REST call)
                    ├── Credit Receiver (Account Service REST call)
                    ├── Save Transaction (SUCCESS)
                    ├── Cache Idempotency Key (Redis, TTL 24h)
                    ├── Publish Event (Kafka)
                    └── Release Lock (finally block)
```

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 4.x |
| Database | PostgreSQL |
| Cache | Redis |
| Message Broker | Apache Kafka |
| Authentication | JWT (jjwt 0.11.5) |
| HTTP Client | RestTemplate |
| Build | Maven |

---

## Project Structure

```
src/main/java/com/darshanpc/transactionservice/
├── controller/
│   └── TransactionController.java     ← payment endpoints
├── dto/
│   ├── TransactionRequest.java
│   └── TransactionResponse.java
├── model/
│   ├── Transaction.java               ← transaction entity
│   └── TransactionStatus.java         ← PENDING / SUCCESS / FAILED
├── repository/
│   └── TransactionRepository.java
├── security/
│   ├── JwtService.java                ← token validation
│   ├── JwtAuthFilter.java             ← request filter
│   └── SecurityConfig.java
├── config/
│   ├── RedisConfig.java               ← Redis template configuration
│   └── RestTemplateConfig.java        ← HTTP client bean
└── service/
    ├── TransactionService.java        ← core payment logic
    └── DistributedLockService.java    ← Redis lock acquire/release
```

---

## Payment Processing Pipeline

Every payment request goes through this exact sequence:

```
1.  Validate JWT token
2.  Check Redis for idempotency key  →  if HIT: return existing transaction
3.  Check Postgres for idempotency key  →  if HIT: cache in Redis, return
4.  Save transaction as PENDING in Postgres
5.  Acquire Redis distributed lock on sender ID
6.  If lock fails: mark FAILED, throw error
7.  Call Account Service: withdraw from sender
8.  Call Account Service: deposit to receiver
9.  Mark transaction SUCCESS in Postgres
10. Cache idempotency key in Redis (TTL 24 hours)
11. Fetch sender and receiver emails from Account Service
12. Publish payment event to Kafka topic
13. Release Redis lock (always in finally block)
14. Return transaction response
```

If any step from 7–12 throws an exception:
- Transaction is marked `FAILED` in Postgres
- Redis lock is released
- Error is propagated to the client

---

## API Reference

All endpoints require:
```
Authorization: Bearer <jwt-token>
```

#### Process Payment
```
POST /api/transactions
```

**Request:**
```json
{
  "senderId": "uuid-of-sender",
  "receiverId": "uuid-of-receiver",
  "amount": 500.00,
  "idempotencyKey": "unique-request-id"
}
```

**Response:** `201 Created`
```json
{
  "id": "uuid",
  "senderId": "uuid",
  "receiverId": "uuid",
  "amount": 500.00,
  "status": "SUCCESS",
  "idempotencyKey": "unique-request-id",
  "createdAt": "2024-01-01T00:00:00"
}
```

**Error responses:**

| Status | Reason |
|---|---|
| `400` | Insufficient balance |
| `400` | Payment already in progress (lock not acquired) |
| `401` | Missing or invalid JWT token |

#### Get Transaction
```
GET /api/transactions/{id}
```

---

## Core Engineering Concepts

### Idempotency
The `idempotencyKey` is a client-provided unique identifier for each payment attempt. The system checks Redis first (O(1)) — if found, the existing transaction is returned immediately without touching Postgres or processing any payment. If Redis misses (restart, TTL expiry), Postgres is checked as a reliable fallback. On successful processing, the key is cached in Redis with a 24-hour TTL.

This guarantees that retried requests due to network timeouts, client bugs, or user double-clicks never result in duplicate charges.

### Distributed Locking
Before processing any payment, a Redis lock is acquired on the sender's account ID using `SETNX` (set if not exists) with a 30-second TTL. This ensures only one payment request per sender processes at a time — preventing the race condition where two concurrent requests both read the same balance and both pass the funds check.

The lock is always released in a `finally` block regardless of whether the payment succeeds or fails.

### Fault Tolerance
The `@Transactional(noRollbackFor = RuntimeException.class)` annotation ensures that when a payment fails midway (e.g., Account Service is down after debit but before credit), the `FAILED` status is persisted to the database. This gives full visibility into partial failures and prevents silent data loss.

---

## Running Locally

### Prerequisites
- Java 17+
- Maven
- Docker (for PostgreSQL, Redis, Kafka)
- Account Service running on port 8081

### 1. Start infrastructure

From the parent repo:
```bash
docker-compose up -d postgres-transaction redis kafka zookeeper
```

### 2. Configure environment

Create a `.env` file in the project root:
```env
DB_URL=jdbc:postgresql://localhost:5435/transaction_db
DB_USERNAME=admin
DB_PASSWORD=admin123
```

### 3. Run the service

```bash
mvn spring-boot:run
```

Service starts on `http://localhost:8082`

---

## Environment Variables

| Variable | Description |
|---|---|
| `DB_URL` | PostgreSQL JDBC URL |
| `DB_USERNAME` | Database username |
| `DB_PASSWORD` | Database password |
| `jwt.secret` | JWT signing secret — must match Account Service |
| `jwt.expiration` | Token expiry in ms |

---

## Part of

This service is part of the **Distributed Payment Processing System**.

| Service | Repo |
|---|---|
| Account Service | [payment-processing-account-service](https://github.com/darshanPC25/payment-processing-account-service) |
| Transaction Service | You are here |
| Notification Service | [payment-processing-notification-service](https://github.com/darshanPC25/payment-processing-notification-service) |
| System Overview | [payment-processing-system](https://github.com/darshanPC25/payment-processing-system) |
