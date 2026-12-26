package tomato;
import java.util.*;
import org.springframework.data.geo.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoSearchCommandArgs;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api/riders/{riderId}")
class Dispatch {
    record Ping(double lat, double lng) {}
    private final JdbcTemplate db; private final TransactionTemplate tx; private final StringRedisTemplate redis;
    Dispatch(JdbcTemplate db, TransactionTemplate tx, StringRedisTemplate redis) { this.db = db; this.tx = tx; this.redis = redis; }

    @PostMapping("/location")
    void location(@PathVariable long riderId, @RequestBody Ping p) {
        if (Math.abs(p.lat()) > 85 || Math.abs(p.lng()) > 180) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid location");
        redis.opsForGeo().add("riders", new Point(p.lng(), p.lat()), String.valueOf(riderId));
        db.update("insert into riders(id,last_seen) values(?,now(3)) on duplicate key update last_seen=now(3)", riderId);
    }

    @GetMapping("/offers")
    Map<String, Object> offers(@PathVariable long riderId) {
        return Map.of("offers", db.queryForList(
            "select id as offer_id, order_id from offers where rider_id=? and status='PENDING' and expires_at>now(3)", riderId));
    }

    @PostMapping("/offers/{offerId}/accept")
    Map<String, Object> accept(@PathVariable long riderId, @PathVariable long offerId) {
        tx.executeWithoutResult(t -> {
            require(db.update("update offers set status='ACCEPTED' where id=? and rider_id=? and status='PENDING' and expires_at>now(3)", offerId, riderId));
            require(db.update("update orders set rider_id=? where id=(select order_id from offers where id=?) and rider_id is null and status='READY'", riderId, offerId));
            require(db.update("update riders set load_count=load_count+1 where id=? and load_count<capacity", riderId));
        });
        return Map.of("accepted", true);
    }

    private void require(int rows) {
        if (rows != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Offer not available");
    }

    // Run only one app instance: this worker assumes it is the only dispatcher.
    @Scheduled(fixedDelay = 1000)
    void work() {
        Long size = redis.opsForList().size("dispatch");
        for (long i = 0; size != null && i < size; i++) {
            String id = redis.opsForList().rightPopAndLeftPush("dispatch", "dispatch");
            if (id == null) return;
            var rows = db.queryForList("select lat,lng from orders where id=? and status='READY' and rider_id is null", id);
            if (rows.isEmpty()) { redis.opsForList().remove("dispatch", 0, id); continue; }
            if (count("select count(*) from offers where order_id=? and status='PENDING' and expires_at>now(3)", id) > 0) continue;
            offer(id, (Double) rows.get(0).get("lat"), (Double) rows.get(0).get("lng"));
        }
    }

    private void offer(String orderId, double lat, double lng) {
        var found = redis.opsForGeo().search("riders", GeoReference.fromCoordinate(lng, lat),
            new Distance(5, Metrics.KILOMETERS), GeoSearchCommandArgs.newGeoSearchArgs().sortAscending());
        if (found == null) return;
        for (var r : found) {
            String rider = r.getContent().getName();
            boolean free = count("select count(*) from riders where id=? and load_count<capacity and last_seen>now(3)-interval 60 second", rider) > 0;
            boolean recent = count("select count(*) from offers where order_id=? and rider_id=? and expires_at>now(3)-interval 2 minute", orderId, rider) > 0;
            if (free && !recent) {
                db.update("insert into offers(order_id,rider_id,expires_at) values(?,?,now(3)+interval 30 second)", orderId, rider);
                return;
            }
        }
    }

    private int count(String sql, Object... args) { return db.queryForObject(sql, Integer.class, args); }
}
