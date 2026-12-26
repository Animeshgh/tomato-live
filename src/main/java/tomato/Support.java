package tomato;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@RestController @RequestMapping("/api/support")
class Support {
    record Ask(Long order_id, String question) {}
    private final JdbcTemplate db; private final Orders orders; private final String key, model;
    Support(JdbcTemplate db, Orders orders, @Value("${llm.key}") String key, @Value("${llm.model}") String model) {
        this.db = db; this.orders = orders; this.key = key; this.model = model;
    }

    @PostMapping("/ask")
    Map<String, Object> ask(@RequestBody Ask a, @RequestAttribute long uid, @RequestAttribute String role) {
        if (a.order_id() == null || a.question() == null || a.question().isBlank() || a.question().length() > 500)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "order_id and question are required");
        var data = new LinkedHashMap<>(orders.get(a.order_id(), uid, role)); // access check
        data.put("delay_reason", reason(a.order_id()));
        String answer = "Your order status is " + data.get("status") + ". Delay reason: " + data.get("delay_reason") + ".";
        if (!key.isBlank()) try { answer = askModel(a.question(), data.toString()); } catch (Exception ignored) { }
        return Map.of("answer", answer, "status", data.get("status"), "delay_reason", data.get("delay_reason"));
    }

    @GetMapping("/delays")
    List<Map<String, Object>> delays(@RequestAttribute String role) {
        if (!role.equals("admin")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admins only");
        var ids = db.queryForList("select id from orders where status not in ('DELIVERED','CANCELLED') and created_at<now()-interval 45 minute", Long.class);
        return ids.stream().map(id -> Map.<String, Object>of("order_id", id, "reason", reason(id))).toList();
    }

    private String reason(long id) {
        var o = db.queryForMap("select status,paid,rider_id,created_at<now()-interval 45 minute late from orders where id=?", id);
        String status = (String) o.get("status");
        if (((Number) o.get("late")).intValue() == 0 || status.equals("DELIVERED") || status.equals("CANCELLED")) return "NOT_LATE";
        if (status.equals("PLACED")) return Boolean.TRUE.equals(o.get("paid")) ? "RESTAURANT_NOT_ACCEPTED" : "PAYMENT_PENDING";
        if (status.equals("ACCEPTED")) return "FOOD_PREPARING";
        if (status.equals("READY")) return o.get("rider_id") == null ? "NO_RIDER_AVAILABLE" : "WAITING_FOR_PICKUP";
        return "RIDER_IN_TRANSIT";
    }

    private String askModel(String question, String data) {
        var client = RestClient.builder().baseUrl("https://api.anthropic.com").defaultHeader("x-api-key", key)
            .defaultHeader("anthropic-version", "2023-06-01").build();
        var tool = Map.of("name", "get_order", "description", "Read the real data of the customer's order",
            "input_schema", Map.of("type", "object", "properties", Map.of()));
        var messages = new ArrayList<Object>(List.of(Map.of("role", "user", "content", question)));
        var body = new HashMap<String, Object>(Map.of("model", model, "max_tokens", 1000, "tools", List.of(tool), "messages", messages,
            "system", "Answer only from the get_order result. Never guess a status or a time."));
        body.put("tool_choice", Map.of("type", "tool", "name", "get_order"));
        JsonNode first = client.post().uri("/v1/messages").body(body).retrieve().body(JsonNode.class);
        var results = new ArrayList<Object>();
        for (JsonNode block : first.path("content"))
            if (block.path("type").asText().equals("tool_use"))
                results.add(Map.of("type", "tool_result", "tool_use_id", block.path("id").asText(), "content", data));
        messages.add(Map.of("role", "assistant", "content", first.path("content")));
        messages.add(Map.of("role", "user", "content", results));
        body.put("tool_choice", Map.of("type", "none"));
        JsonNode second = client.post().uri("/v1/messages").body(body).retrieve().body(JsonNode.class);
        for (JsonNode block : second.path("content"))
            if (block.path("type").asText().equals("text")) return block.path("text").asText();
        throw new IllegalStateException("No answer");
    }
}
