package es.upm.miw.oneleft.plans.infrastructure.rest;

import es.upm.miw.oneleft.plans.domain.model.DraftUnavailableException;
import es.upm.miw.oneleft.plans.domain.model.JoinRejectedException;
import es.upm.miw.oneleft.plans.domain.model.MaterialNotFoundException;
import es.upm.miw.oneleft.plans.domain.model.MemoryForbiddenException;
import es.upm.miw.oneleft.plans.domain.model.MemoryNotFoundException;
import es.upm.miw.oneleft.plans.domain.model.MemoryStorageUnavailableException;
import es.upm.miw.oneleft.plans.domain.model.NotOrganizerException;
import es.upm.miw.oneleft.plans.domain.model.PersonActivityException;
import es.upm.miw.oneleft.plans.domain.model.PlanLimitException;
import es.upm.miw.oneleft.plans.domain.model.PlanNotFoundException;
import es.upm.miw.oneleft.plans.domain.model.TrustedLinkNotFoundException;
import es.upm.miw.oneleft.plans.domain.model.ValidationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps domain exceptions to HTTP responses in the Problem Details format (RFC 9457). Each problem carries a stable
 * {@code code} property that clients use to show the message in the user's language.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    static final String CODE = "code";
    static final String GENERIC_VALIDATION = "validation";

    @ExceptionHandler(PlanNotFoundException.class)
    ProblemDetail notFound(PlanNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, exception.getMessage(), PlanNotFoundException.CODE);
    }

    /** The request is valid but conflicts with the current state of the plan (full, started...). */
    @ExceptionHandler(JoinRejectedException.class)
    ProblemDetail conflict(JoinRejectedException exception) {
        return problem(HttpStatus.CONFLICT, exception.getMessage(), exception.code());
    }

    /** Someone already organizes as many plans at once as their reputation allows (HU-063). */
    @ExceptionHandler(PlanLimitException.class)
    ProblemDetail tooManyPlans(PlanLimitException exception) {
        var problem = problem(HttpStatus.CONFLICT, exception.getMessage(), PlanLimitException.CODE);
        problem.setProperty("max", exception.max());
        return problem;
    }

    /** Only the organizer can decide on the requests of their plan (HU-069) or cancel it. */
    @ExceptionHandler(NotOrganizerException.class)
    ProblemDetail notOrganizer(NotOrganizerException exception) {
        return problem(HttpStatus.FORBIDDEN, exception.getMessage(), NotOrganizerException.CODE);
    }

    @ExceptionHandler(PersonActivityException.class)
    ProblemDetail personActivity(PersonActivityException exception) {
        var status = switch (exception.reason()) {
            case PRIVATE -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return problem(status, exception.getMessage(), exception.code());
    }

    /** The language model of HU-010 cannot be used: the rest of the service works as usual. */
    @ExceptionHandler(DraftUnavailableException.class)
    ProblemDetail draftUnavailable(DraftUnavailableException exception) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "The assistant is not available now",
                DraftUnavailableException.CODE);
    }

    @ExceptionHandler(MaterialNotFoundException.class)
    ProblemDetail materialNotFound(MaterialNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, exception.getMessage(), MaterialNotFoundException.CODE);
    }

    @ExceptionHandler(MemoryNotFoundException.class)
    ProblemDetail memoryNotFound(MemoryNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, exception.getMessage(), MemoryNotFoundException.CODE);
    }

    /** The album is only for the group of the plan, and each photo is only removed by whoever uploaded it (HU-052). */
    @ExceptionHandler(MemoryForbiddenException.class)
    ProblemDetail memoryForbidden(MemoryForbiddenException exception) {
        return problem(HttpStatus.FORBIDDEN, exception.getMessage(), exception.code());
    }

    /** The storage of the photos does not answer: the rest of the service works as usual. */
    @ExceptionHandler(MemoryStorageUnavailableException.class)
    ProblemDetail memoryStorageUnavailable(MemoryStorageUnavailableException exception) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage(),
                MemoryStorageUnavailableException.CODE);
    }

    /** One answer for every link that shows nothing (HU-034): missing, expired and revoked cannot be told apart. */
    @ExceptionHandler(TrustedLinkNotFoundException.class)
    ProblemDetail trustedLinkNotFound(TrustedLinkNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, exception.getMessage(), TrustedLinkNotFoundException.CODE);
    }

    @ExceptionHandler(ValidationException.class)
    ProblemDetail invalid(ValidationException exception) {
        return problem(HttpStatus.BAD_REQUEST, exception.getMessage(), exception.code());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badRequest(IllegalArgumentException exception) {
        return problem(HttpStatus.BAD_REQUEST, exception.getMessage(), GENERIC_VALIDATION);
    }

    private static ProblemDetail problem(HttpStatus status, String detail, String code) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty(CODE, code);
        return problem;
    }
}
