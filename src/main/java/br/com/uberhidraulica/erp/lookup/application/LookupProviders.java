package br.com.uberhidraulica.erp.lookup.application;

import java.util.Map;
import java.util.Optional;

/** Portas para os provedores externos; a infraestrutura implementa com HTTP. */
public final class LookupProviders {
    private LookupProviders() {}

    /** Falha do provedor (não confundir com "não encontrado", que é {@link Optional#empty()}). */
    public static final class ProviderFailure extends RuntimeException {
        public enum Reason { RATE_LIMITED, UNAVAILABLE }

        private final Reason reason;

        public ProviderFailure(Reason reason, String detail) {
            super(detail, null, false, false);
            this.reason = reason;
        }

        public Reason reason() { return reason; }
    }

    /** CNPJ na BrasilAPI; o JSON cru é mapeado na camada de aplicação. */
    public interface CnpjProvider {
        Optional<Map<String, Object>> find(String cnpj);
    }

    /** Um provedor de CEP, já traduzido para o vocabulário comum. */
    public interface CepProvider {
        String name();

        Optional<CepResult> find(String zipCode);
    }

    public record CepResult(String zipCode, String street, String district, String city, String state, String ibgeCode) {}
}
