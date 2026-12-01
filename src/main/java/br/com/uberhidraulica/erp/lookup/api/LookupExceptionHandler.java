package br.com.uberhidraulica.erp.lookup.api;

import br.com.uberhidraulica.erp.lookup.domain.LookupException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

@RestControllerAdvice(basePackages = "br.com.uberhidraulica.erp.lookup")
public class LookupExceptionHandler {
    @ExceptionHandler(LookupException.class)
    ResponseEntity<ErrorResponse> handle(LookupException e) {
        HttpStatus status = switch (e.kind()) {
            case INVALID -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).body(new ErrorResponse(e.code(), e.getMessage(), List.of()));
    }

    record ErrorResponse(String code, String message, List<String> details) {}
}
