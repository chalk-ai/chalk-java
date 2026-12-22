package ai.chalk.internal.request;

import ai.chalk.exceptions.ServerException;
import ai.chalk.internal.config.models.SourcedConfig;
import ai.chalk.internal.request.models.SendRequestParams;
import com.sun.net.httpserver.HttpServer;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TestQueryErrors {
    @Test
    void explainsOnlineQueryOnly() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new AtomicInteger();
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            String response = exchange.getRequestURI().getPath().endsWith("feather")
                    ? "{\"message\":\"Previous wording\",\"status\":503}"
                    : "NO HEALTHY UPSTREAM";
            byte[] body = response.getBytes();
            exchange.sendResponseHeaders(503, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
            var cfg = SourcedConfig.fromBuilder("test");
            var handler = new RequestHandler(null, SourcedConfig.fromBuilder(endpoint),
                    endpoint, cfg, cfg, cfg, cfg, null, null, Optional.empty());
            for (String path : new String[]{"/v1/query/online", "/v1/query/feather", "/v1/upload/single"}) {
                var request = new SendRequestParams.Builder(Duration.ofSeconds(3))
                        .path(path).method("POST").isEngineRequest(true).body("query").dontRefresh(true).build();
                var error = assertThrows(ServerException.class, () -> handler.sendRequest(request));
                assertEquals(503, error.getStatusCode());
                if (path.endsWith("feather")) {
                    assertEquals("Previous wording", error.getMessage());
                } else if (path.endsWith("online")) {
                    assertEquals(QueryErrors.HINT, error.getMessage());
                } else {
                    assertFalse(error.getMessage().contains(QueryErrors.HINT));
                }
            }
            assertEquals(3, calls.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void preservesGrpcStatusAndOriginalError() {
        var original = Status.UNAVAILABLE.withDescription("upstream connect error or disconnect").asRuntimeException();
        var error = assertThrows(StatusRuntimeException.class,
                () -> QueryErrors.onlineQuery(() -> { throw original; }, null));
        assertEquals(Status.Code.UNAVAILABLE, error.getStatus().getCode());
        assertSame(original, error.getCause());
        assertEquals(QueryErrors.HINT, error.getStatus().getDescription());
        assertSame(original, assertThrows(StatusRuntimeException.class,
                () -> QueryErrors.onlineQuery(() -> { throw original; }, "branch")));
    }
}
