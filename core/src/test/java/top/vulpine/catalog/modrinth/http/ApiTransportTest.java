package top.vulpine.catalog.modrinth.http;

import com.sun.net.httpserver.HttpServer;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import top.vulpine.catalog.Errors;
import top.vulpine.commons.log.Logger;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DisplayName("ApiTransport")
class ApiTransportTest {

    @TempDir
    private Path folder;

    private HttpServer server;

    private String url;

    private ApiTransport transport;

    @BeforeAll
    static void logger() {
        Logger.builder().logger(ComponentLogger.logger("Catalog")).build();
    }

    @BeforeEach
    void setUp() throws IOException {

        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.start();

        url = "http://127.0.0.1:" + server.getAddress().getPort();
        transport = new ApiTransport(url, "Catalog tests", null, null, 100, 1);
    }

    @AfterEach
    void tearDown() {
        transport.close();
        server.stop(0);
    }

    private static String failure(CompletableFuture<?> request) {
        return Errors.rootMessage(assertThrows(CompletionException.class, request::join));
    }

    @Test
    @DisplayName("a failed request is told without its address")
    void failed() {

        assertEquals("Could not reach Modrinth (error 503)", failure(transport.get("/search", String.class)));
        assertEquals("Download failed (error 503)",
                failure(transport.download(url + "/plugin.jar", folder.resolve("plugin.jar"))));

        server.stop(0);

        assertEquals("Could not reach Modrinth", failure(transport.get("/search", String.class)));
        assertEquals("Download failed",
                failure(transport.download(url + "/plugin.jar", folder.resolve("plugin.jar"))));
    }

}
