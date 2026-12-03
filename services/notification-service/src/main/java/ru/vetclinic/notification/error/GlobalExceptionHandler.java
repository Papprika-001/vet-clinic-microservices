package ru.vetclinic.notification.error;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final MediaType PROBLEM_JSON = MediaType.parseMediaType("application/problem+json");

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> handleApiException(ApiException ex, HttpServletRequest request) {
        String traceId = UUID.randomUUID().toString();
        log.warn("API error [traceId={}]: status={} title={} detail={}",
                traceId, ex.getStatus().value(), ex.getTitle(), ex.getMessage());
        return buildProblem(ex.getType(), ex.getTitle(), ex.getStatus(), ex.getMessage(), request.getRequestURI(), traceId);
    }

    @ExceptionHandler({MissingRequestHeaderException.class, MissingServletRequestParameterException.class, IllegalArgumentException.class})
    public ResponseEntity<Map<String, Object>> handleBadRequest(Exception ex, HttpServletRequest request) {
        String traceId = UUID.randomUUID().toString();
        return buildProblem(
                "https://vetclinic.ru/errors/bad-request",
                "Некорректный запрос",
                HttpStatus.BAD_REQUEST,
                ex.getMessage(),
                request.getRequestURI(),
                traceId
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleGeneric(Exception ex, HttpServletRequest request) {
        String traceId = UUID.randomUUID().toString();
        log.error("Unexpected error [traceId={}]", traceId, ex);
        return buildProblem(
                "https://vetclinic.ru/errors/internal-error",
                "Внутренняя ошибка сервера",
                HttpStatus.INTERNAL_SERVER_ERROR,
                ex.getMessage() != null ? ex.getMessage() : "Unexpected error",
                request.getRequestURI(),
                traceId
        );
    }

    private ResponseEntity<Map<String, Object>> buildProblem(
            String type, String title, HttpStatus status, String detail, String instance, String traceId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type);
        body.put("title", title);
        body.put("status", status.value());
        body.put("detail", detail);
        body.put("instance", instance);
        body.put("traceId", traceId);
        return ResponseEntity.status(status).contentType(PROBLEM_JSON).body(body);
    }
}
