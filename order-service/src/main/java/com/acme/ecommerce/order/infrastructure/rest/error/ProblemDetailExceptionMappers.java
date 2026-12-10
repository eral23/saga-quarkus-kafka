package com.acme.ecommerce.order.infrastructure.rest.error;

import com.acme.ecommerce.order.domain.exception.InvalidOrderException;
import com.acme.ecommerce.order.domain.exception.OrderNotFoundException;
import com.acme.ecommerce.order.infrastructure.rest.generated.model.FieldError;
import com.acme.ecommerce.order.infrastructure.rest.generated.model.ProblemDetail;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Traduce TODAS las excepciones a Problem Details (RFC 9457), tal como declara el contrato.
 * Quarkus elige el mapper cuyo tipo de excepción sea el más específico.
 */
public class ProblemDetailExceptionMappers {

    private static final Logger LOG = Logger.getLogger(ProblemDetailExceptionMappers.class);

    public static final MediaType PROBLEM_JSON = new MediaType("application", "problem+json");
    private static final String PROBLEM_BASE_URI = "https://api.acme.example/problems/";
    private static final URI ABOUT_BLANK = URI.create("about:blank");

    // ---------- Errores de negocio ----------

    @ServerExceptionMapper
    public Response mapOrderNotFound(OrderNotFoundException e, UriInfo uriInfo) {
        return problemResponse(Response.Status.NOT_FOUND, type("order-not-found"),
                "Order not found", e.getMessage(), uriInfo, null);
    }

    @ServerExceptionMapper
    public Response mapInvalidOrder(InvalidOrderException e, UriInfo uriInfo) {
        return problemResponse(422, type("business-rule-violation"),
                "Business rule violated", e.getMessage(), uriInfo, null);
    }

    // ---------- Errores de contrato (cliente) ----------

    /** Bean Validation generada desde el contrato (minimum, pattern, minItems...). */
    @ServerExceptionMapper
    public Response mapConstraintViolation(ConstraintViolationException e, UriInfo uriInfo) {
        List<FieldError> errors = e.getConstraintViolations().stream()
                .map(v -> new FieldError(toFieldPath(v), v.getMessage()))
                .sorted(Comparator.comparing(FieldError::getField).thenComparing(FieldError::getMessage))
                .toList();
        return problemResponse(Response.Status.BAD_REQUEST, type("validation-error"),
                "Validation failed", "The request does not satisfy the API contract", uriInfo, errors);
    }

    /** JSON con tipos incorrectos o campos requeridos ausentes. */
    @ServerExceptionMapper
    public Response mapMismatchedInput(MismatchedInputException e, UriInfo uriInfo) {
        String field = toFieldPath(e.getPath());
        List<FieldError> errors = field.isEmpty()
                ? null
                : List.of(new FieldError(field, "missing or has an invalid type/format"));
        return problemResponse(Response.Status.BAD_REQUEST, type("malformed-request"),
                "Malformed request body", "The request body does not match the expected structure", uriInfo, errors);
    }

    /** JSON sintácticamente inválido. Nunca se devuelve el mensaje de Jackson (filtra detalles internos). */
    @ServerExceptionMapper
    public Response mapJsonProcessing(JsonProcessingException e, UriInfo uriInfo) {
        return problemResponse(Response.Status.BAD_REQUEST, type("malformed-request"),
                "Malformed request body", "The request body is not valid JSON", uriInfo, null);
    }

    // ---------- Errores HTTP genéricos y fallback ----------

    /** 404 de ruta, 405, 406, 415... Conserva las cabeceras originales (p. ej. Allow). */
    @ServerExceptionMapper
    public Response mapWebApplicationException(WebApplicationException e, UriInfo uriInfo) {
        // Quarkus REST envuelve los errores de parseo de Jackson en un WebApplicationException(400)
        if (e.getCause() instanceof MismatchedInputException mismatch) {
            return mapMismatchedInput(mismatch, uriInfo);
        }
        if (e.getCause() instanceof JsonProcessingException jsonError) {
            return mapJsonProcessing(jsonError, uriInfo);
        }

        Response original = e.getResponse();
        int status = original.getStatus();
        // Solo exponemos el mensaje si no envuelve una causa interna (evita filtrar detalles de librerías)
        String reason = Response.Status.Family.familyOf(status) == Response.Status.Family.SERVER_ERROR
                || e.getCause() != null
                ? original.getStatusInfo().getReasonPhrase()
                : e.getMessage();
        if (status >= 500) {
            LOG.errorf(e, "HTTP %d on %s", status, uriInfo.getPath());
        }
        ProblemDetail problem = problem(ABOUT_BLANK, original.getStatusInfo().getReasonPhrase(),
                status, reason, uriInfo, null);
        return Response.fromResponse(original).type(PROBLEM_JSON).entity(problem).build();
    }

    /** Último recurso: se registra con un id de correlación y NUNCA se expone el stacktrace. */
    @ServerExceptionMapper
    public Response mapUnexpected(Exception e, UriInfo uriInfo) {
        String errorId = UUID.randomUUID().toString();
        LOG.errorf(e, "Unexpected error errorId=%s path=%s", errorId, uriInfo.getPath());
        return problemResponse(Response.Status.INTERNAL_SERVER_ERROR, type("internal-error"),
                "Internal Server Error", "Unexpected error. Reference id: " + errorId, uriInfo, null);
    }

    // ---------- Helpers ----------

    private static Response problemResponse(Response.Status status, URI type, String title, String detail,
                                            UriInfo uriInfo, List<FieldError> errors) {
        return problemResponse(status.getStatusCode(), type, title, detail, uriInfo, errors);
    }

    private static Response problemResponse(int status, URI type, String title, String detail,
                                            UriInfo uriInfo, List<FieldError> errors) {
        return Response.status(status)
                .type(PROBLEM_JSON)
                .entity(problem(type, title, status, detail, uriInfo, errors))
                .build();
    }

    private static ProblemDetail problem(URI type, String title, int status, String detail,
                                         UriInfo uriInfo, List<FieldError> errors) {
        return new ProblemDetail(type, title, status)
                .detail(detail)
                .instance(URI.create(uriInfo.getRequestUri().getRawPath()))
                // null (no lista vacía) para que Jackson lo omita con serialization-inclusion=non_null
                .errors(errors == null || errors.isEmpty() ? null : errors);
    }

    private static URI type(String slug) {
        return URI.create(PROBLEM_BASE_URI + slug);
    }

    /**
     * "createOrder.createOrderRequest.items[0].quantity" -> "items[0].quantity"
     * "listOrders.size"                                  -> "size"
     */
    private static String toFieldPath(ConstraintViolation<?> violation) {
        List<Path.Node> nodes = new ArrayList<>();
        violation.getPropertyPath().forEach(nodes::add);

        StringBuilder path = new StringBuilder();
        for (int i = 0; i < nodes.size(); i++) {
            Path.Node node = nodes.get(i);
            ElementKind kind = node.getKind();
            boolean last = i == nodes.size() - 1;

            if (kind == ElementKind.METHOD || kind == ElementKind.CONSTRUCTOR
                    || kind == ElementKind.CROSS_PARAMETER || kind == ElementKind.RETURN_VALUE) {
                continue;
            }
            if (kind == ElementKind.PARAMETER && !last) {
                continue; // el parámetro es el body: interesan sus propiedades, no su nombre Java
            }
            if (node.isInIterable() && node.getIndex() != null) {
                path.append('[').append(node.getIndex()).append(']');
            }
            if (kind != ElementKind.CONTAINER_ELEMENT && node.getName() != null) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(node.getName());
            }
        }
        return path.toString();
    }

    private static String toFieldPath(List<JsonMappingException.Reference> references) {
        StringBuilder path = new StringBuilder();
        for (JsonMappingException.Reference reference : references) {
            if (reference.getFieldName() != null) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(reference.getFieldName());
            } else if (reference.getIndex() >= 0) {
                path.append('[').append(reference.getIndex()).append(']');
            }
        }
        return path.toString();
    }
}
