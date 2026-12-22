package ai.chalk.internal.request;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class QueryErrors {
    static final String HINT = "This query engine is scaling up from zero. Please retry in a moment.";

    private QueryErrors() {}

    static boolean matches(byte[] body) {
        String prefix = new String(body, 0, Math.min(body.length, 512), StandardCharsets.UTF_8)
                .toLowerCase(Locale.ROOT);
        return prefix.contains("upstream connect error") || prefix.contains("no healthy upstream");
    }

    public static <T> T onlineQuery(Supplier<T> call, String branch, BooleanSupplier queryClosed) {
        try {
            return call.get();
        } catch (StatusRuntimeException e) {
            Status status = e.getStatus();
            String details = status.getDescription();
            // Token refresh can fail before the query starts, so only explain errors from a completed query RPC.
            if ((branch == null || branch.isBlank()) && queryClosed.getAsBoolean()
                    && status.getCode() == Status.Code.UNAVAILABLE
                    && details != null && matches(details.getBytes(StandardCharsets.UTF_8))) {
                throw status.withDescription(HINT).withCause(e).asRuntimeException(e.getTrailers());
            }
            throw e;
        }
    }
}
