package ai.chalk.internal.request;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.Supplier;

public final class QueryErrors {
    static final String HINT = "The query engine is temporarily unavailable. It may be scaling back up after a period of inactivity. Retry your query in a few seconds.";

    private QueryErrors() {}

    static boolean matches(byte[] body) {
        String prefix = new String(body, 0, Math.min(body.length, 512), StandardCharsets.UTF_8)
                .toLowerCase(Locale.ROOT);
        return !prefix.contains(HINT.toLowerCase(Locale.ROOT))
                && (prefix.contains("upstream connect error") || prefix.contains("no healthy upstream"));
    }

    public static <T> T onlineQuery(Supplier<T> call, String branch) {
        try {
            return call.get();
        } catch (StatusRuntimeException e) {
            Status status = e.getStatus();
            String details = status.getDescription();
            if ((branch == null || branch.isBlank()) && status.getCode() == Status.Code.UNAVAILABLE
                    && details != null && matches(details.getBytes(StandardCharsets.UTF_8))) {
                throw status.withDescription(HINT + " " + details).withCause(e).asRuntimeException(e.getTrailers());
            }
            throw e;
        }
    }
}
