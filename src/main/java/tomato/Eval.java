package tomato;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
class Eval {
    record Near(double lat, double lng) {}
    record Request(int riders, int restaurants, int customers, Near near, Integer rider_capacity) {}
    private final JdbcTemplate db; private final Auth auth; private final boolean enabled;
    Eval(JdbcTemplate db, Auth auth, @Value("${eval.enabled}") boolean enabled) { this.db = db; this.auth = auth; this.enabled = enabled; }

    @PostMapping("/api/eval/actors")
    Map<String, Object> actors(@RequestBody Request r) {
        if (!enabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found");
        if (r.near() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "near is required");
        return Map.of("riders", make(r.riders(), "rider", r), "restaurants", make(r.restaurants(), "restaurant", r),
            "customers", make(r.customers(), "customer", r));
    }

    private List<Map<String, Object>> make(int n, String role, Request r) {
        var list = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < n; i++) {
            var key = new GeneratedKeyHolder();
            db.update(c -> {
                var s = c.prepareStatement("insert into users(role,lat,lng) values(?,?,?)", new String[]{"id"});
                s.setString(1, role); s.setDouble(2, r.near().lat()); s.setDouble(3, r.near().lng());
                return s;
            }, key);
            long id = key.getKey().longValue();
            var actor = new LinkedHashMap<String, Object>(Map.of("id", id, "token", auth.token(id, role)));
            if (role.equals("rider")) {
                int capacity = r.rider_capacity() == null ? 2 : r.rider_capacity();
                db.update("insert into riders(id,capacity,last_seen) values(?,?,now(3)-interval 1 day)", id, capacity);
                actor.put("capacity", capacity);
            }
            list.add(actor);
        }
        return list;
    }
}
