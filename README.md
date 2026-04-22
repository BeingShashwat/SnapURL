# SnapURL — Counter-Based URL Shortener

A Spring Boot URL shortener using a Redis atomic counter for short code generation and Redis caching for fast redirects.

## How it works

```
POST /v1/url
  → Redis INCR (global counter)
  → Base62 encode
  → Save to H2 DB
  → Cache mapping in Redis

GET /{shortCode}
  → Redis cache hit → redirect (no DB touch)
  → Redis cache miss → DB lookup → recache → redirect

Click counts
  → Redis INCR on every redirect (url-shortener:clicks:{code})
  → ClickCountSyncService flushes to DB every 5 minutes
```

## Prerequisites

- Java 17+
- Maven 3.8+
- Redis 7+ (local or Docker)

## Start Redis

```bash
docker run -d -p 6379:6379 redis:7-alpine
```

## Run the app

```bash
./mvnw spring-boot:run
```

App starts at **http://localhost:8080**. H2 database is created at `./data/url-shortener.mv.db`.  
H2 console: **http://localhost:8080/h2-console** (JDBC URL: `jdbc:h2:file:./data/url-shortener`)

## Run tests

```bash
./mvnw test
```

## Build artifact

```bash
./mvnw -DskipTests package
```

## Configuration

All in `src/main/resources/application.properties`:

| Property | Default | Description |
|---|---|---|
| `app.base-url` | `http://localhost:8080` | Prefix used in the short URL returned to the client |
| `app.redis.counter-key` | `url-shortener:global-counter` | Redis key for the global atomic counter |
| `app.redis.cache-ttl-minutes` | `60` | How long redirect mappings are cached in Redis |
| `app.redis.click-sync-interval-ms` | `300000` | How often (ms) Redis click counts are flushed to the DB |

## API Reference

### Create short URL
```
POST /v1/url
Content-Type: application/json

{
  "longUrl": "https://example.com/very/long/path",
  "customCode": "my-demo",            // optional — 4–20 alphanumeric chars
  "expirationDate": "2026-12-31T23:59:00"  // optional — ISO-8601, must be future
}
```

**201 Created**
```json
{
  "shortCode": "my-demo",
  "shortUrl": "http://localhost:8080/my-demo",
  "longUrl": "https://example.com/very/long/path",
  "customCode": true,
  "expirationDate": null
}
```

### Redirect
```
GET /{shortCode}
GET /v1/url/{shortCode}
```
302 redirect to the original URL. Returns 410 Gone if the URL has expired, 404 if not found.

### Get stats
```
GET /v1/url/{shortCode}/stats
```
**200 OK**
```json
{
  "shortCode": "my-demo",
  "shortUrl": "http://localhost:8080/my-demo",
  "longUrl": "https://example.com/very/long/path",
  "customCode": true,
  "clickCount": 42,
  "createdAt": "2026-04-10T20:38:00",
  "expiresAt": null,
  "lastAccessedAt": "2026-05-29T11:22:00",
  "expired": false
}
```

### Delete short URL
```
DELETE /v1/url/{shortCode}
```
**204 No Content** — removes from DB, evicts Redis cache and click count key.

## Error responses

All errors return `{ "timestamp": "...", "message": "..." }` with appropriate HTTP status:

| Status | When |
|---|---|
| 400 Bad Request | Invalid longUrl, past expiration, bad custom code format |
| 404 Not Found | Short code doesn't exist |
| 409 Conflict | Custom code already taken |
| 410 Gone | Short URL has expired |

## Architecture

High-level system design is included in `SnapURLHLD.drawio`.

Last updated: April 2026.
