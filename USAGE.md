# Party ID Generation Service — Usage Guide

## Overview

The Party ID Generation Service assigns unique 10-digit numeric identifiers to banking parties (individuals and organisations). It exposes a single REST endpoint that is idempotent, concurrency-safe, and rate-limited per source system.

---

## Prerequisites

| Requirement | Version |
|---|---|
| Java | 17+ |
| Maven | 3.8+ |
| MongoDB | 6+ (running locally with authentication) |

---

## Running the Service

**1. Ensure MongoDB is running** with a user that has `readWrite` access:

```bash
# Example: start mongod and connect
mongosh "mongodb://mongoadmin:secret@localhost:27017/partydb?authSource=admin"
```

**2. Build and run**

```bash
cd demo
mvn spring-boot:run
```

The service starts on `http://localhost:8080`.

---

## Configuration

All settings live in `src/main/resources/application.properties`.

| Property | Default | Description |
|---|---|---|
| `spring.data.mongodb.uri` | `mongodb://mongoadmin:secret@localhost:27017/partydb?authSource=admin` | MongoDB connection URI (include credentials) |
| `app.segment.size` | `1000` | Number of IDs reserved per MongoDB fetch |
| `app.segment.prefetch-threshold` | `0.75` | Fraction of segment consumed before async prefetch triggers |
| `app.segment.max-retries` | `5` | Max MongoDB retry attempts on segment fetch failure |
| `app.segment.backoff-initial-ms` | `1000` | Initial backoff delay (ms) for exponential retry |
| `app.rate-limit.requests-per-second` | `10` | Max requests per second per source system |
| `app.rate-limit.requests-per-minute` | `100` | Max requests per minute per source system |
| `app.audit.enabled` | `true` | Set to `false` to disable audit log writes to MongoDB |

---

## API Reference

### POST /api/v1/parties

Registers a party and returns its assigned Party ID. The operation is **idempotent** — submitting the same `sourceIdentifierId` + `sourceSystem` combination always returns the same `partyId`.

#### Request

```
POST /api/v1/parties
Content-Type: application/json
X-Correlation-Id: <optional-uuid>
```

```json
{
  "sourceIdentifierId": "CUST-98765",
  "sourceSystem": "CORE_BANKING",
  "partyType": "INDIVIDUAL"
}
```

| Field | Type | Required | Description |
|---|---|---|---|
| `sourceIdentifierId` | string | yes | The identifier the source system uses to refer to this party |
| `sourceSystem` | string | yes | Name of the calling system (used for rate limiting and audit) |
| `partyType` | string | yes | `INDIVIDUAL` or `ORGANISATION` |

**Optional request header:**

| Header | Description |
|---|---|
| `X-Correlation-Id` | Caller-supplied correlation ID. If omitted, a UUID is generated. Echoed back in the response body and `X-Correlation-Id` response header. |

#### Response — 200 OK

```json
{
  "partyId": "0000098765",
  "correlationId": "550e8400-e29b-41d4-a716-446655440000",
  "generatedAt": "2025-03-26T10:15:30.123456Z"
}
```

| Field | Description |
|---|---|
| `partyId` | 10-digit numeric ID. Starts with `0` for `INDIVIDUAL`, `9` for `ORGANISATION`. |
| `correlationId` | Echoed from `X-Correlation-Id` request header, or a generated UUID if none was supplied. |
| `generatedAt` | UTC timestamp at which this response was generated (ISO-8601). |

#### Party ID Format

```
INDIVIDUAL   →  0XXXXXXXXX  (e.g. 0000012345)
ORGANISATION →  9XXXXXXXXX  (e.g. 9000000001)
```

---

## Error Responses

All error responses follow [RFC 9457 Problem Details](https://www.rfc-editor.org/rfc/rfc9457) format.

### 400 Bad Request — Validation failure

```json
{
  "status": 400,
  "title": "Bad Request",
  "detail": "Validation failed: partyType must be INDIVIDUAL or ORGANISATION",
  "errors": [
    "partyType must be INDIVIDUAL or ORGANISATION"
  ]
}
```

**Triggers:**
- `sourceIdentifierId` is missing or blank
- `sourceSystem` is missing or blank
- `partyType` is missing or not `INDIVIDUAL`/`ORGANISATION`

### 429 Too Many Requests — Rate limit exceeded

```json
{
  "status": 429,
  "title": "Too Many Requests",
  "detail": "Rate limit exceeded for sourceSystem: CORE_BANKING"
}
```

| Header | Value | Description |
|---|---|---|
| `Retry-After` | `1` | Seconds to wait before retrying |

Rate limits are applied **per `sourceSystem`** value. One system's limit does not affect others.

### 503 Service Unavailable — Transient outage

```json
{
  "status": 503,
  "title": "Service Unavailable",
  "detail": "Service is initialising, please retry shortly",
  "retryable": true
}
```

Returned when the ID generator is still initialising on startup, or when MongoDB is unreachable and the in-memory segment is exhausted.

### 500 Internal Server Error

```json
{
  "status": 500,
  "title": "Internal Server Error",
  "detail": "An internal error occurred"
}
```

---

## Correlation ID Tracing

Every request is assigned a correlation ID for end-to-end tracing:

- Supply `X-Correlation-Id: <your-uuid>` in the request header to propagate your own ID
- If omitted, the service generates a UUID
- The correlation ID is echoed in:
  - The `X-Correlation-Id` **response header**
  - The `correlationId` field in the **response body**
  - Every **audit log entry** for that request

```bash
curl -X POST http://localhost:8080/api/v1/parties \
  -H "Content-Type: application/json" \
  -H "X-Correlation-Id: my-trace-id-123" \
  -d '{"sourceIdentifierId":"CUST-001","sourceSystem":"CRM","partyType":"INDIVIDUAL"}'
```

---

## Idempotency

The same `sourceIdentifierId` + `sourceSystem` always returns the same `partyId`:

```bash
# First call — creates the party
curl -s -X POST http://localhost:8080/api/v1/parties \
  -H "Content-Type: application/json" \
  -d '{"sourceIdentifierId":"CUST-001","sourceSystem":"CRM","partyType":"INDIVIDUAL"}'
# → {"partyId":"0000000001","correlationId":"...","generatedAt":"..."}

# Second call — returns the same ID
curl -s -X POST http://localhost:8080/api/v1/parties \
  -H "Content-Type: application/json" \
  -d '{"sourceIdentifierId":"CUST-001","sourceSystem":"CRM","partyType":"INDIVIDUAL"}'
# → {"partyId":"0000000001","correlationId":"...","generatedAt":"..."}
```

---

## Example Requests

**Register an individual:**

```bash
curl -X POST http://localhost:8080/api/v1/parties \
  -H "Content-Type: application/json" \
  -d '{
    "sourceIdentifierId": "NI-123456A",
    "sourceSystem": "KYC_SERVICE",
    "partyType": "INDIVIDUAL"
  }'
```

**Register an organisation:**

```bash
curl -X POST http://localhost:8080/api/v1/parties \
  -H "Content-Type: application/json" \
  -d '{
    "sourceIdentifierId": "CRN-00987654",
    "sourceSystem": "LOAN_ORIGINATION",
    "partyType": "ORGANISATION"
  }'
```

---

## Swagger UI

Interactive API documentation:

```
http://localhost:8080/swagger-ui.html
```

Raw OpenAPI spec (JSON):

```
http://localhost:8080/v3/api-docs
```

---

## Observability

### Health check

```
GET http://localhost:8080/actuator/health
```

### Prometheus metrics

```
GET http://localhost:8080/actuator/prometheus
```

Key metrics:

| Metric | Description |
|---|---|
| `segment.utilisation` | Current segment consumption fraction per `partyType` (0.0–1.0) |
| `segment.prefetch.latency` | Time taken to fetch a new segment from MongoDB |
| `segment.fetch.retry` | MongoDB retry count per segment fetch |
| `segment.exhaustion.alert` | Incremented when utilisation > 90% and next segment unavailable |
| `audit.write.failure` | Count of failed audit log writes |

---

## Audit Log

Every Party ID generation or lookup event is written asynchronously to the `party_audit_log` MongoDB collection (when `app.audit.enabled=true`).

Records are append-only and include:

| Field | Description |
|---|---|
| `partyId` | The assigned Party ID |
| `partyType` | `INDIVIDUAL` or `ORGANISATION` |
| `sourceSystem` | Calling system name |
| `sourceSystemIdentifierId` | Source system's own identifier |
| `timestamp` | UTC timestamp of the event |
| `correlationId` | Request correlation ID for end-to-end tracing |
| `outcome` | `CREATED` (new party) or `EXISTING_RETURNED` (idempotent lookup) |

To disable audit logging:

```properties
app.audit.enabled=false
```

---

## Running Tests

**Unit and property-based tests** (no MongoDB required):

```bash
cd demo
mvn test -Dtest="Segment*,PartyId*,AuditLog*,RateLimit*,GlobalException*,Metrics*,Restart*"
```

**Integration tests** (requires MongoDB on `localhost:27017` with `mongoadmin`/`secret`):

```bash
cd demo
mvn clean test -Dtest="PartyIdIntegrationTest,DemoApplicationTests"
```

> Run `mvn clean test` (not just `mvn test`) to ensure stale compiled classes are removed before running.

**All tests:**

```bash
cd demo
mvn clean test
```
