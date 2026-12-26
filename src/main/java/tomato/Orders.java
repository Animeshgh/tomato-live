package tomato;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api/orders")
class Orders {
    record NewOrder(long restaurantId, BigDecimal total, double lat, double lng) {}
    record Status(String status) {}
    private static final Map<String, Set<String>> NEXT = Map.of(
        "PLACED", Set.of("ACCEPTED", "CANCELLED"), "ACCEPTED", Set.of("READY", "CANCELLED"),
        "READY", Set.of("PICKED_UP", "CANCELLED"), "PICKED_UP", Set.of("DELIVERED"));
    private final JdbcTemplate db; private final TransactionTemplate tx; private final StringRedisTemplate redis;
    Orders(JdbcTemplate db, TransactionTemplate tx, StringRedisTemplate redis) { this.db = db; this.tx = tx; this.redis = redis; }

    @PostMapping
    Map<String, Object> create(@RequestHeader("Idempotency-Key") String key, @RequestBody NewOrder o,
            @RequestAttribute long uid, @RequestAttribute String role) {
        if (!role.equals("customer")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Customers only");
        if (db.queryForObject("select count(*) from users where id=? and role='restaurant'", Integer.class, o.restaurantId()) == 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown restaurant");
        if (o.total() == null || o.total().signum() <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid total");
        if (Math.abs(o.lat()) > 85 || Math.abs(o.lng()) > 180 || key.isBlank() || key.length() > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid location or key");
        try {
            db.update("insert into orders(customer_id,restaurant_id,idem_key,total,lat,lng) values(?,?,?,?,?,?)",
                uid, o.restaurantId(), key, o.total(), o.lat(), o.lng());
        } catch (DuplicateKeyException ignored) { }
        return db.queryForMap("select id,status,total from orders where customer_id=? and idem_key=?", uid, key);
    }

    @GetMapping("/{id}")
    Map<String, Object> get(@PathVariable long id, @RequestAttribute long uid, @RequestAttribute String role) {
        check(id, uid, role);
        var rows = db.queryForList("select id,status,total,paid,rider_id from orders where id=?", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
        return rows.get(0);
    }

    private void check(long id, long uid, String role) {
        String column = switch (role) { case "customer" -> "customer_id"; case "restaurant" -> "restaurant_id"; case "rider" -> "rider_id"; default -> "id"; };
        long value = role.equals("admin") ? id : uid;
        if (db.queryForObject("select count(*) from orders where id=? and " + column + "=?", Integer.class, id, value) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
    }

    @PostMapping("/{id}/status")
    Map<String, Object> move(@PathVariable long id, @RequestBody Status body,
            @RequestAttribute long uid, @RequestAttribute String role) {
        String to = body.status();
        check(id, uid, role);
        tx.executeWithoutResult(t -> {
            var o = db.queryForList("select status,paid,rider_id from orders where id=? for update", id);
            if (o.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
            String from = (String) o.get(0).get("status");
            Object rider = o.get(0).get("rider_id");
            boolean legal = to != null && NEXT.getOrDefault(from, Set.of()).contains(to);
            if ("ACCEPTED".equals(to)) legal &= Boolean.TRUE.equals(o.get(0).get("paid"));
            if ("PICKED_UP".equals(to)) legal &= rider != null;
            boolean permitted = role.equals("admin") || switch (String.valueOf(to)) {
                case "ACCEPTED", "READY" -> role.equals("restaurant");
                case "PICKED_UP", "DELIVERED" -> role.equals("rider");
                case "CANCELLED" -> role.equals("restaurant") || role.equals("customer") && from.equals("PLACED");
                default -> false;
            };
            if (!permitted) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not allowed");
            if (!legal) throw new ResponseStatusException(HttpStatus.CONFLICT, "Illegal status change");
            db.update("update orders set status=? where id=?", to, id);
            if (rider != null && (to.equals("DELIVERED") || to.equals("CANCELLED")))
                db.update("update riders set load_count=load_count-1 where id=?", rider);
        });
        if ("READY".equals(to)) redis.opsForList().leftPush("dispatch", String.valueOf(id));
        return get(id, uid, role);
    }
}
