"""Race tests + load simulator. Usage: python simulate.py  (app running with EVAL_ENABLED=true)"""
import hashlib, hmac, json, random, time, uuid, urllib.request, urllib.error
from concurrent.futures import ThreadPoolExecutor

BASE = "http://localhost:8080"

def call(method, path, body=None, token=None, headers=None):
    data = None if body is None else json.dumps(body).encode()
    h = {"Content-Type": "application/json", **(headers or {})}
    if token: h["Authorization"] = "Bearer " + token
    try:
        with urllib.request.urlopen(urllib.request.Request(BASE + path, data, h, method=method)) as r:
            text = r.read()
            return r.status, json.loads(text) if text else None
    except urllib.error.HTTPError as e:
        return e.code, None

def actors(riders, capacity, near):
    return call("POST", "/api/eval/actors", {"riders": riders, "restaurants": 1, "customers": 1,
        "near": near, "rider_capacity": capacity})[1]

def ready_order(a, near):
    shop, cust = a["restaurants"][0], a["customers"][0]
    o = call("POST", "/api/orders", {"restaurantId": shop["id"], "total": 250, **near}, cust["token"],
             {"Idempotency-Key": str(uuid.uuid4())})[1]
    raw = json.dumps({"id": str(uuid.uuid4()), "type": "payment.succeeded",
                      "data": {"order_id": o["id"], "amount": 250}}).encode()
    t = str(int(time.time()))
    sig = hmac.new(b"whsec_aiopen_r2_test", t.encode() + b"." + raw, hashlib.sha256).hexdigest()
    urllib.request.urlopen(urllib.request.Request(BASE + "/api/payments/webhook", raw,
        {"Content-Type": "application/json", "X-Signature": f"t={t},v1={sig}"}, method="POST"))
    for s in ("ACCEPTED", "READY"):
        call("POST", f"/api/orders/{o['id']}/status", {"status": s}, shop["token"])
    return o["id"]

def ping(r, near):
    code = call("POST", f"/api/riders/{r['id']}/location", near, r["token"])[0]
    if code != 200: print("ping failed:", code)
    
def offers(r): return call("GET", f"/api/riders/{r['id']}/offers", token=r["token"])[1]["offers"]
def accept(r, offer): return call("POST", f"/api/riders/{r['id']}/offers/{offer}/accept", token=r["token"])[0]

def race_test():
    near = {"lat": random.uniform(10, 20), "lng": 80.0}  # fresh area, away from other riders
    a = actors(1, 1, near); r = a["riders"][0]
    code = call("POST", f"/api/riders/{r['id']}/location", near, r["token"])[0]
    assert code == 200, f"ping failed: {code}"
    ready_order(a, near); ready_order(a, near)

    ids = []
    for _ in range(20):
        ids = [o["offer_id"] for o in offers(r)]
        if len(ids) == 2:
            break
        time.sleep(1)
    assert len(ids) == 2, f"expected 2 offers, got {len(ids)}"

    with ThreadPoolExecutor(4) as pool:
        codes = list(pool.map(lambda i: accept(r, i), ids * 2))
    assert codes.count(200) == 1, f"capacity broken: {codes}"
    print("Race test passed")

def simulate(orders=200, riders=100):
    near = {"lat": random.uniform(22, 23), "lng": 88.36}
    a = actors(riders, 2, near)
    for r in a["riders"]: ping(r, near)
    with ThreadPoolExecutor(10) as pool:
        pending = set(pool.map(lambda _: ready_order(a, near), range(orders)))
    deadline = time.time() + 600
    while pending and time.time() < deadline:
        for r in a["riders"]:
            ping(r, {"lat": near["lat"] + random.uniform(-.01, .01), "lng": near["lng"]})
            for o in offers(r):
                if accept(r, o["offer_id"]) == 200:
                    for s in ("PICKED_UP", "DELIVERED"):
                        call("POST", f"/api/orders/{o['order_id']}/status", {"status": s}, r["token"])
                    pending.discard(o["order_id"])
        print("orders left:", len(pending)); time.sleep(1)

race_test()
simulate()
