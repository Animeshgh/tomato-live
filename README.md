# Tomato Live

Run: `docker compose up -d`, set `EVAL_ENABLED=true`, then `mvn spring-boot:run`. API docs: /docs

- Send `Authorization: Bearer <token>`; get tokens from POST /api/eval/actors.
- Order body: `{"restaurantId":1,"total":250,"lat":22.57,"lng":88.36}` (lat/lng = drop point).
- Tracking: GET /api/orders/{id}/track (SSE), every 2 seconds. ETA = straight-line distance at 20 km/h.
- Dispatch: Redis list queue, one app instance, 30 s offers, 5 km radius.
- Register and login: /api/auth. Set ADMIN_PASSWORD for admin@tomato.local.
- AI support: set ANTHROPIC_API_KEY (without it, a fixed answer from real data).
- Race test and simulator: python simulate.py
