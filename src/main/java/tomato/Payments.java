package tomato;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class Payments {
    private final JdbcTemplate db; private final String secret; private final ObjectMapper json;
    Payments(JdbcTemplate db, @Value("${webhook.secret}") String secret, ObjectMapper json) { this.db = db; this.secret = secret; this.json = json; }

    @Transactional
    @PostMapping("/api/payments/webhook")
    public void webhook(@RequestHeader("X-Signature") String header, @RequestBody byte[] raw) throws Exception {
        var m = java.util.regex.Pattern.compile("t=(\\d{1,12}),v1=([0-9a-f]{64})").matcher(header);
        if (!m.matches() || Math.abs(System.currentTimeMillis() / 1000 - Long.parseLong(m.group(1))) > 300) throw bad();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update((m.group(1) + ".").getBytes(StandardCharsets.UTF_8));
        if (!MessageDigest.isEqual(mac.doFinal(raw), HexFormat.of().parseHex(m.group(2)))) throw bad();
        var event = json.readTree(raw);
        if (!"payment.succeeded".equals(event.path("type").asText())) return;
        if (db.update("insert ignore into payment_events(id) values(?)", event.path("id").asText()) == 0) return;
        int paid = db.update("update orders set paid=true where id=? and total=?",
            event.path("data").path("order_id").asText(), event.path("data").path("amount").decimalValue());
        if (paid != 1) throw bad();
    }
    private ResponseStatusException bad() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment event"); }
}
