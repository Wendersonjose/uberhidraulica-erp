package br.com.uberhidraulica.erp.lookup.infrastructure;

import br.com.uberhidraulica.erp.lookup.application.LookupProviders.CepProvider;
import br.com.uberhidraulica.erp.lookup.application.LookupProviders.CepResult;
import br.com.uberhidraulica.erp.lookup.application.LookupProviders.CnpjProvider;
import br.com.uberhidraulica.erp.lookup.application.RegistryLookupService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Provedores e endereços-base. Os endereços vêm só de configuração (nunca da requisição), com os públicos como
 * padrão; testes apontam para um servidor local.
 */
@Configuration
class LookupProviderConfiguration {

    @Bean
    RegistryLookupService registryLookupService(
            @Value("${app.lookup.brasilapi-base-url:https://brasilapi.com.br}") String brasilApi,
            @Value("${app.lookup.viacep-base-url:https://viacep.com.br}") String viaCep,
            @Value("${app.lookup.connect-timeout:3s}") Duration connectTimeout,
            @Value("${app.lookup.read-timeout:6s}") Duration readTimeout,
            @Value("${app.lookup.cache-ttl:30m}") Duration cacheTtl) {
        JsonHttpProvider brasil = new JsonHttpProvider("BRASILAPI", brasilApi, connectTimeout, readTimeout);
        JsonHttpProvider via = new JsonHttpProvider("VIACEP", viaCep, connectTimeout, readTimeout);
        CnpjProvider cnpj = value -> brasil.get("/api/cnpj/v1/{cnpj}", value);
        return new RegistryLookupService(cnpj, List.of(brasilApiCep(brasil), viaCep(via)), Clock.systemUTC(), cacheTtl);
    }

    static CepProvider brasilApiCep(JsonHttpProvider http) {
        return new CepProvider() {
            public String name() { return "BRASILAPI"; }

            public Optional<CepResult> find(String zip) {
                return http.get("/api/cep/v2/{cep}", zip).map(body -> new CepResult(text(body, "cep"), text(body, "street"),
                        text(body, "neighborhood"), text(body, "city"), text(body, "state"), null));
            }
        };
    }

    /** ViaCEP responde 200 com {@code {"erro": true}} (às vezes {@code "true"}) para CEP inexistente. */
    static CepProvider viaCep(JsonHttpProvider http) {
        return new CepProvider() {
            public String name() { return "VIACEP"; }

            public Optional<CepResult> find(String zip) {
                return http.get("/ws/{cep}/json/", zip)
                        .filter(body -> !"true".equalsIgnoreCase(String.valueOf(body.get("erro"))))
                        .map(body -> new CepResult(text(body, "cep"), text(body, "logradouro"), text(body, "bairro"),
                                text(body, "localidade"), text(body, "uf"), text(body, "ibge")));
            }
        };
    }

    private static String text(Map<String, Object> body, String key) {
        Object value = body.get(key);
        return value == null ? null : String.valueOf(value);
    }
}
