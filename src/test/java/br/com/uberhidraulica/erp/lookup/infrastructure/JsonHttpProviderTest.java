package br.com.uberhidraulica.erp.lookup.infrastructure;

import br.com.uberhidraulica.erp.lookup.application.LookupProviders.ProviderFailure;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tradução HTTP → resultado dos provedores, contra um servidor local (nenhuma chamada sai da máquina). */
class JsonHttpProviderTest {
    private HttpServer server;
    private String base;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        route("/api/cep/v2/38400000", 200, "{\"cep\":\"38400000\",\"state\":\"MG\",\"city\":\"Uberlândia\",\"neighborhood\":\"Centro\",\"street\":\"Rua X\"}");
        route("/api/cep/v2/99999999", 404, "{\"message\":\"not found\"}");
        route("/api/cep/v2/11111111", 429, "{}");
        route("/api/cep/v2/22222222", 502, "<html>bad gateway</html>");
        route("/api/cep/v2/33333333", 200, "não é json");
        route("/ws/99999999/json/", 200, "{\"erro\": \"true\"}");
        route("/ws/38400000/json/", 200, "{\"cep\":\"38400-000\",\"logradouro\":\"Rua X\",\"bairro\":\"Centro\",\"localidade\":\"Uberlândia\",\"uf\":\"MG\",\"ibge\":\"3170206\"}");
        server.createContext("/api/cep/v2/44444444", exchange -> {
            try { Thread.sleep(1500); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void route(String path, int status, String body) {
        server.createContext(path, exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }

    @AfterEach
    void stop() { server.stop(0); }

    private JsonHttpProvider provider() { return new JsonHttpProvider("TEST", base, Duration.ofSeconds(1), Duration.ofMillis(500)); }

    @Test
    void okIsParsedAndMappedByTheBrasilApiAdapter() {
        var result = LookupProviderConfiguration.brasilApiCep(provider()).find("38400000");
        assertThat(result).hasValueSatisfying(cep -> {
            assertThat(cep.city()).isEqualTo("Uberlândia");
            assertThat(cep.street()).isEqualTo("Rua X");
            assertThat(cep.district()).isEqualTo("Centro");
        });
    }

    @Test
    void viaCepContractIsMappedAndItsErrorFlagMeansNotFound() {
        var viaCep = LookupProviderConfiguration.viaCep(provider());
        assertThat(viaCep.find("38400000")).hasValueSatisfying(cep -> {
            assertThat(cep.city()).isEqualTo("Uberlândia");
            assertThat(cep.ibgeCode()).isEqualTo("3170206");
        });
        assertThat(viaCep.find("99999999")).isEmpty();
    }

    @Test
    void notFoundIsEmpty() {
        assertThat(provider().get("/api/cep/v2/{cep}", "99999999")).isEmpty();
    }

    @Test
    void rateLimitTimeoutServerErrorAndGarbageAreFailures() {
        assertThatThrownBy(() -> provider().get("/api/cep/v2/{cep}", "11111111"))
                .isInstanceOfSatisfying(ProviderFailure.class, f -> assertThat(f.reason()).isEqualTo(ProviderFailure.Reason.RATE_LIMITED));
        for (String zip : new String[]{"22222222", "33333333", "44444444"})
            assertThatThrownBy(() -> provider().get("/api/cep/v2/{cep}", zip))
                    .isInstanceOfSatisfying(ProviderFailure.class, f -> assertThat(f.reason()).isEqualTo(ProviderFailure.Reason.UNAVAILABLE));
    }

    @Test
    void connectionRefusedIsUnavailable() {
        server.stop(0);
        assertThatThrownBy(() -> provider().get("/api/cep/v2/{cep}", "38400000"))
                .isInstanceOfSatisfying(ProviderFailure.class, f -> assertThat(f.reason()).isEqualTo(ProviderFailure.Reason.UNAVAILABLE));
    }
}
