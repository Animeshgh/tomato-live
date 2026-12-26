# Tomato Live: Architecture

One Spring Boot application (one deployable), with MySQL for permanent data and Redis for rider locations and the dispatch queue.

```mermaid
flowchart LR
  Client[Customer / Restaurant / Rider] -->|REST + JWT| App[Spring Boot app]
  Pay[Payment provider] -->|signed webhook| App
  App --> DB[(MySQL)]
  App --> R[(Redis: GEO + queue)]
  W[Dispatch worker] --> R
  W --> DB
  App -->|SSE| Client
  App -.->|tool call, if API key set| LLM[LLM API]
```

The dispatch worker is a scheduled job inside the same app.

## Modules

| File | Job |
|---|---|
| `Auth`, `Accounts` | JWT, roles, register and login |
| `Orders` | Order creation and status changes |
| `Payments` | Webhook verification |
| `Dispatch` | Rider locations, offers, accept, worker |
| `Tracking` | Live updates and ETA |
| `Support` | Order questions and delay reasons |
| `Eval` | Test users for automated tests |

## Order flow

`PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`

- `ACCEPTED` needs a successful payment.
- A customer can cancel only while `PLACED`. A restaurant or admin can cancel before pickup.

## Dispatch

1. When an order becomes `READY`, its ID is pushed to a Redis list.
2. Every second the worker finds riders within 5 km of the restaurant, nearest first.
3. It offers the order to one rider who has free capacity and pinged in the last 60 seconds.
4. The offer expires after 30 seconds, and another rider can then be tried.

## Safety rules

- **Accept** runs in one database transaction: the offer must be pending, the order must have no rider, and the rider must be below capacity. If any check fails, everything rolls back.
- **Order creation:** customer ID and `Idempotency-Key` are unique together.
- **Payments:** HMAC signature and timestamp are checked, and each event ID is processed once.

## Tracking

Server-Sent Events send status and rider location every 2 seconds. ETA uses straight-line distance at 20 km/h.

## Limits

- Only one app instance is supported.
- Without `ANTHROPIC_API_KEY`, support returns a fixed reply and makes no tool calls.
- Open tracking connections are lost on restart.
