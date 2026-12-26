package tomato;
import java.util.Map;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.web.ErrorResponse;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@SpringBootApplication @EnableScheduling
public class App {
    public static void main(String[] args) { SpringApplication.run(App.class, args); }
}

@RestControllerAdvice
class Errors extends ResponseEntityExceptionHandler {
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String message = e instanceof ErrorResponse r && r.getBody().getDetail() != null ? r.getBody().getDetail() : "Invalid request";
        return new ResponseEntity<>(Map.of("error", message), headers, status);
    }
}
