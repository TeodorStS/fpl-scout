package ie.teodor.fplscout.api;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns errors into problem details (RFC 9457). Spring's own texts quote what the caller sent, so only
 * texts written here are passed on.
 */
@RestControllerAdvice
public class ApiErrors extends ResponseEntityExceptionHandler {

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception error, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        if (error instanceof MethodArgumentTypeMismatchException mismatch) {
            name(problem, mismatch.getName(), "is not valid");
        } else if (error instanceof HandlerMethodValidationException invalid) {
            var result = invalid.getParameterValidationResults().get(0);
            name(problem, result.getMethodParameter().getParameterName(),
                    result.getResolvableErrors().get(0).getDefaultMessage());
        } else if (error instanceof ResponseStatusException known) {
            problem.setDetail(known.getReason());
        }
        return super.handleExceptionInternal(error, problem, headers, status, request);
    }

    private static void name(ProblemDetail problem, String parameter, String message) {
        problem.setStatus(HttpStatus.BAD_REQUEST);
        problem.setDetail(parameter + " " + message);
        problem.setProperty("parameter", parameter);
    }
}
