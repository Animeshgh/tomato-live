package tomato;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
class Tracking {
    private final JdbcTemplate db; private final StringRedisTemplate redis; private final Orders orders;
    private final Map<SseEmitter, Long> clients = new ConcurrentHashMap<>();
    Tracking(JdbcTemplate db, StringRedisTemplate redis, Orders orders) { this.db = db; this.redis = redis; this.orders = orders; }

    @GetMapping("/api/orders/{id}/track")
    SseEmitter track(@PathVariable long id, @RequestAttribute long uid, @RequestAttribute String role) {
        orders.get(id, uid, role); // same access check as reading the order
        var emitter = new SseEmitter(0L);
        clients.put(emitter, id);
        emitter.onCompletion(() -> clients.remove(emitter));
        emitter.onError(e -> clients.remove(emitter));
        return emitter;
    }

    @Scheduled(fixedDelay = 2000)
    void push() {
        clients.forEach((emitter, id) -> {
            try {
                var o = db.queryForMap("select o.status,o.rider_id,o.lat,o.lng,u.lat plat,u.lng plng from orders o join users u on u.id=o.restaurant_id where o.id=?", id);
                String status = (String) o.get("status");
                var event = new LinkedHashMap<String, Object>(Map.of("status", status));
                boolean done = status.equals("DELIVERED") || status.equals("CANCELLED");
                if (o.get("rider_id") != null && !done) {
                    var pos = redis.opsForGeo().position("riders", o.get("rider_id").toString());
                    if (pos != null && !pos.isEmpty() && pos.get(0) != null) {
                        Point p = pos.get(0);
                        double lat = (Double) o.get("lat"), lng = (Double) o.get("lng");
                        double plat = (Double) o.get("plat"), plng = (Double) o.get("plng");
                        double km = status.equals("PICKED_UP") ? km(p.getY(), p.getX(), lat, lng)
                            : km(p.getY(), p.getX(), plat, plng) + km(plat, plng, lat, lng);
                        event.put("rider", Map.of("lat", p.getY(), "lng", p.getX()));
                        event.put("etaSeconds", Math.round(km / 20 * 3600)); // assumes 20 km/h
                    }
                }
                emitter.send(event);
                if (done) emitter.complete();
            } catch (Exception e) { clients.remove(emitter); }
        });
    }

    private static double km(double a, double b, double c, double d) {
        double x = Math.sin(Math.toRadians(c - a) / 2), y = Math.sin(Math.toRadians(d - b) / 2);
        return 12742 * Math.asin(Math.sqrt(x * x + Math.cos(Math.toRadians(a)) * Math.cos(Math.toRadians(c)) * y * y));
    }
}
