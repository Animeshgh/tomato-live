package tomato;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
class Auth extends OncePerRequestFilter {
    private final String secret; private final ObjectMapper json;
    Auth(@Value("${jwt.secret}") String secret, ObjectMapper json) { this.secret = secret; this.json = json; }

    String token(long id, String role) {
        String head = encode("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        long exp = System.currentTimeMillis() / 1000 + 86400;
        String body = encode(("{\"sub\":" + id + ",\"role\":\"" + role + "\",\"exp\":" + exp + "}").getBytes(StandardCharsets.UTF_8));
        return head + "." + body + "." + sign(head + "." + body);
    }
    private static String encode(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return encode(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        String path = req.getServletPath();
        if (!path.startsWith("/api/") || path.equals("/api/eval/actors") || path.equals("/api/payments/webhook") || path.startsWith("/api/auth/")) {
            chain.doFilter(req, res); return;
        }
        long uid; String role;
        try {
            String[] p = req.getHeader("Authorization").substring(7).split("\\.");
            if (!MessageDigest.isEqual(sign(p[0] + "." + p[1]).getBytes(), p[2].getBytes())) throw new IllegalArgumentException();
            var c = json.readTree(Base64.getUrlDecoder().decode(p[1]));
            if (c.path("exp").asLong() < System.currentTimeMillis() / 1000) throw new IllegalArgumentException();
            uid = c.path("sub").asLong(); role = c.path("role").asText();
        } catch (Exception e) { deny(res, 401, "Login required"); return; }
        if (path.startsWith("/api/riders/") && !(role.equals("rider") && path.startsWith("/api/riders/" + uid + "/"))) {
            deny(res, 403, "Not allowed"); return;
        }
        req.setAttribute("uid", uid); req.setAttribute("role", role);
        chain.doFilter(req, res);
    }
    private void deny(HttpServletResponse res, int status, String message) throws IOException {
        res.setStatus(status); res.setContentType("application/json");
        res.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
