package ai.chalk.internal.request;

import ai.chalk.internal.config.models.SourcedConfig;
import ai.chalk.internal.request.models.SendRequestParams;
import com.sun.net.httpserver.HttpServer;
import io.grpc.Deadline;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class TestQueryRetry {
    @Test
    void httpRetriesOnlyDirectQueries() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new AtomicInteger();
        server.createContext("/", exchange -> {
            boolean cold = calls.incrementAndGet() == 1;
            byte[] body = cold ? "upstream connect error".getBytes() : exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(cold ? 503 : 200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            for (boolean direct : new boolean[]{true, false}) {
                calls.set(0);
                var cfg = SourcedConfig.fromBuilder("test");
                var handler = new RequestHandler(null, SourcedConfig.fromBuilder(direct ? "https://api.example" : endpoint),
                        endpoint, cfg, cfg, cfg, cfg, null, null, Optional.empty());
                var response = handler.sendRequest(new SendRequestParams.Builder(Duration.ofSeconds(3))
                        .path("/v1/query/online").method("POST").isEngineRequest(true).body("query")
                        .dontRefresh(true).returnErrorResponses(true).build());
                assertEquals(direct ? 200 : 503, response.statusCode());
                assertEquals(direct ? 2 : 1, calls.get());
                assertTrue(new String(response.body()).contains(direct ? "query" : "upstream connect error"));
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void grpcRetriesOnlyGatewayFailuresWithinDeadline() {
        var calls = new AtomicInteger();
        Supplier<String> send = () -> {
            if (calls.incrementAndGet() == 1) {
                throw Status.UNAVAILABLE.withDescription("No healthy upstream").asRuntimeException();
            }
            return "ok";
        };
        assertEquals("ok", QueryRetry.grpc(true, null, send));
        assertEquals(2, calls.get());
        calls.set(0);
        assertThrows(StatusRuntimeException.class, () -> QueryRetry.grpc(false, null, send));
        calls.set(0);
        assertThrows(StatusRuntimeException.class,
                () -> QueryRetry.grpc(true, Deadline.after(50, TimeUnit.MILLISECONDS), send));
        var error = Status.UNAVAILABLE.withDescription("application").asRuntimeException();
        assertSame(error, assertThrows(StatusRuntimeException.class,
                () -> QueryRetry.grpc(true, null, () -> { throw error; })));
    }
}
