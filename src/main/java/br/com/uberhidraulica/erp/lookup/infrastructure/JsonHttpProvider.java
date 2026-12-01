package br.com.uberhidraulica.erp.lookup.infrastructure;

import br.com.uberhidraulica.erp.lookup.application.LookupProviders.ProviderFailure;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * GET de JSON em um provedor com endereço-base fixo em configuração, sem seguir redirecionamento (a chamada nunca sai
 * para um host que não esteja configurado). 400/404 = não encontrado; 429 = limite;
 * timeout, falha de conexão, 5xx e corpo que não é JSON = indisponível.
 */
class JsonHttpProvider {
    private final RestClient client;
    private final String name;

    JsonHttpProvider(String name, String baseUrl, Duration connectTimeout, Duration readTimeout) {
        this.name = name;
        HttpClient http = HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory)
                .defaultHeader("Accept", MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader("User-Agent", "oficina-erp-lookup")
                .build();
    }

    @SuppressWarnings("unchecked")
    Optional<Map<String, Object>> get(String path, Object... variables) {
        try {
            return client.get().uri(path, variables).exchange((request, response) -> {
                int status = response.getStatusCode().value();
                if (status == 400 || status == 404) return Optional.<Map<String, Object>>empty();
                if (status == 429) throw new ProviderFailure(ProviderFailure.Reason.RATE_LIMITED, name + " HTTP 429");
                if (!response.getStatusCode().is2xxSuccessful()) throw new ProviderFailure(ProviderFailure.Reason.UNAVAILABLE, name + " HTTP " + status);
                Map<String, Object> body = response.bodyTo(Map.class);
                if (body == null) throw new ProviderFailure(ProviderFailure.Reason.UNAVAILABLE, name + " resposta vazia");
                return Optional.of(body);
            });
        } catch (ProviderFailure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new ProviderFailure(ProviderFailure.Reason.UNAVAILABLE, name + " " + failure.getClass().getSimpleName());
        }
    }
}
