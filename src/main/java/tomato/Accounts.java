package tomato;
import java.security.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api/auth")
class Accounts implements CommandLineRunner {
    record Register(String email, String password, String role, Double lat, Double lng) {}
    record Login(String email, String password) {}
    private final JdbcTemplate db; private final Auth auth; private final String adminPassword;
    Accounts(JdbcTemplate db, Auth auth, @Value("${admin.password}") String adminPassword) { this.db = db; this.auth = auth; this.adminPassword = adminPassword; }

    public void run(String... args) {
        if (!adminPassword.isBlank())
            db.update("insert ignore into users(role,email,password_hash) values('admin','admin@tomato.local',?)", hash(adminPassword, salt()));
    }

    @PostMapping("/register")
    Map<String, Object> register(@RequestBody Register r) {
        if (r.email() == null || !r.email().contains("@") || r.password() == null || r.password().length() < 8
                || r.role() == null || !Set.of("customer", "restaurant", "rider").contains(r.role())
                || r.role().equals("restaurant") && (r.lat() == null || r.lng() == null))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid registration");
        try {
            db.update("insert into users(role,email,password_hash,lat,lng) values(?,?,?,?,?)", r.role(), r.email(), hash(r.password(), salt()), r.lat(), r.lng());
        } catch (DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already used"); }
        long id = db.queryForObject("select id from users where email=?", Long.class, r.email());
        if (r.role().equals("rider")) db.update("insert into riders(id,last_seen) values(?,now(3)-interval 1 day)", id);
        return Map.of("id", id, "token", auth.token(id, r.role()));
    }

    @PostMapping("/login")
    Map<String, Object> login(@RequestBody Login l) {
        var rows = db.queryForList("select id,role,password_hash from users where email=?", l.email());
        if (rows.isEmpty() || l.password() == null) throw wrong();
        String stored = (String) rows.get(0).get("password_hash");
        byte[] salt = Base64.getDecoder().decode(stored.split(":")[0]);
        if (!MessageDigest.isEqual(stored.getBytes(), hash(l.password(), salt).getBytes())) throw wrong();
        long id = ((Number) rows.get(0).get("id")).longValue();
        return Map.of("id", id, "token", auth.token(id, (String) rows.get(0).get("role")));
    }

    private ResponseStatusException wrong() { return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Wrong email or password"); }
    private static byte[] salt() { byte[] s = new byte[16]; new SecureRandom().nextBytes(s); return s; }
    private static String hash(String password, byte[] salt) {
        try {
            byte[] h = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(new PBEKeySpec(password.toCharArray(), salt, 100_000, 256)).getEncoded();
            return Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(h);
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
}
