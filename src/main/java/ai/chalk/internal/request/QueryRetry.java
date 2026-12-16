package ai.chalk.internal.request;

import io.grpc.Context;
import io.grpc.Deadline;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

public final class QueryRetry {
    private static final Metadata.Key<String> PUSHBACK =
            Metadata.Key.of("grpc-retry-pushback-ms", Metadata.ASCII_STRING_MARSHALLER);
    private Deadline stop;
    private long delayMillis = 250;

    public static boolean direct(URI target, URI api) {
        return target.getHost() != null && api.getHost() != null
                && !"api.chalk.ai".equalsIgnoreCase(target.getHost())
                && (!target.getHost().equalsIgnoreCase(api.getHost()) || port(target) != port(api));
    }

    private static int port(URI uri) {
        if (uri.getPort() != -1) return uri.getPort();
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    boolean pause(byte[] body, Deadline deadline) {
        String prefix = new String(body, 0, Math.min(body.length, 512), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        if (!prefix.contains("no healthy upstream") && !prefix.contains("upstream connect error")
                && !prefix.contains("scaling up from zero")) return false;
        if (stop == null) {
            stop = Deadline.after(60, TimeUnit.SECONDS);
            if (deadline != null) stop = stop.minimum(deadline);
        }
        if (stop.timeRemaining(TimeUnit.MILLISECONDS) <= delayMillis || Context.current().isCancelled()) return false;
        try {
            Thread.sleep(delayMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        delayMillis = Math.min(5000, delayMillis * 2);
        return !stop.isExpired() && !Context.current().isCancelled();
    }

    public static <T> T grpc(boolean direct, Deadline deadline, Supplier<T> send) {
        if (!direct) return send.get();
        var retry = new QueryRetry();
        while (true) {
            try {
                return send.get();
            } catch (StatusRuntimeException error) {
                var status = error.getStatus();
                if (status.getCode() != Status.Code.UNAVAILABLE || status.getDescription() == null
                        || (error.getTrailers() != null && error.getTrailers().containsKey(PUSHBACK))
                        || !retry.pause(status.getDescription().getBytes(StandardCharsets.UTF_8), deadline)) {
                    throw error;
                }
            }
        }
    }
}
