## Requirements
Java 21 or newer, Maven, Docker. MySQL runs on port 3307.

## Design choices
- One rider per order: accept runs in one transaction with conditional updates.
- Capacity: rider load increases only while below capacity.
- Riders silent for 60 seconds get no offers.
- Order flow: PLACED, ACCEPTED (only after payment), READY, PICKED_UP, DELIVERED.

## Known limits
- ETA is a straight-line estimate.
- Run only one app instance.

## AI usage
AI (Claude) wrote most of the code. I set it up, ran it locally
and ran the race test in simulate.py, which passed.## Live demo
API: https://tomato-live-production-d0ba1f66.up.railway.app
Docs: https://tomato-live-production-d0ba1f66.up.railway.app/docs

## Requirements
Java 21 or newer, Maven, Docker. MySQL runs on port 3307.

## Design choices
- One rider per order: accept runs in one transaction with conditional updates.
- Capacity: rider load increases only while below capacity.
- Riders silent for 60 seconds get no offers.
- Order flow: PLACED, ACCEPTED (only after payment), READY, PICKED_UP, DELIVERED.

## Known limits
- ETA is a straight-line estimate.
- Run only one app instance.
- Without ANTHROPIC_API_KEY, AI support gives a fixed reply with no tool calls.

## AI usage
AI (Claude) wrote most of the code. I set it up, ran it locally
and on Railway, and ran the race test in simulate.py, which passed.# Tomato Live

Run: `docker compose up -d`, set `EVAL_ENABLED=true`, then `mvn spring-boot:run`. API docs: /docs

- Send `Authorization: Bearer <token>`; get tokens from POST /api/eval/actors.
- Order body: `{"restaurantId":1,"total":250,"lat":22.57,"lng":88.36}` (lat/lng = drop point).
- Tracking: GET /api/orders/{id}/track (SSE), every 2 seconds. ETA = straight-line distance at 20 km/h.
- Dispatch: Redis list queue, one app instance, 30 s offers, 5 km radius.
- Register and login: /api/auth. Set ADMIN_PASSWORD for admin@tomato.local.
- AI support: set ANTHROPIC_API_KEY (without it, a fixed answer from real data).
- Race test and simulator: python simulate.py
