package br.com.uberhidraulica.erp.lookup.application;

import br.com.uberhidraulica.erp.lookup.application.LookupProviders.CepProvider;
import br.com.uberhidraulica.erp.lookup.application.LookupProviders.CepResult;
import br.com.uberhidraulica.erp.lookup.application.LookupProviders.CnpjProvider;
import br.com.uberhidraulica.erp.lookup.application.LookupProviders.ProviderFailure;
import br.com.uberhidraulica.erp.lookup.domain.AddressLookup;
import br.com.uberhidraulica.erp.lookup.domain.CompanyLookup;
import br.com.uberhidraulica.erp.lookup.domain.LookupException;
import br.com.uberhidraulica.erp.shared.document.TaxIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Consulta de CNPJ e CEP para preencher cadastros (BUG-002, BUG-003).
 *
 * <p>CEP: BrasilAPI v2 primeiro e ViaCEP de reserva — a reserva entra quando o principal falha, não encontra ou
 * devolve endereço sem cidade/UF. CNPJ: BrasilAPI; quando o endereço da Receita vem incompleto e há CEP, o CEP
 * completa só os campos ausentes (número e complemento da empresa são preservados). Respostas boas ficam em um
 * cache curto de memória, para não repetir a mesma consulta a cada tecla nem estourar limite do provedor.</p>
 */
public class RegistryLookupService {
    private static final Logger log = LoggerFactory.getLogger(RegistryLookupService.class);
    private static final int CACHE_SIZE = 500;

    private final CnpjProvider cnpjProvider;
    private final List<CepProvider> cepProviders;
    private final Clock clock;
    private final Duration cacheTtl;
    private final Map<String, Cached<?>> cache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Cached<?>> eldest) { return size() > CACHE_SIZE; }
    };

    private record Cached<T>(T value, Instant expiresAt) {}

    public RegistryLookupService(CnpjProvider cnpjProvider, List<CepProvider> cepProviders, Clock clock, Duration cacheTtl) {
        this.cnpjProvider = cnpjProvider;
        this.cepProviders = List.copyOf(cepProviders);
        this.clock = clock;
        this.cacheTtl = cacheTtl;
    }

    // ------------------------------------------------------------------ CEP

    public AddressLookup address(String rawZipCode) {
        String zipCode = normalizeZipCode(rawZipCode);
        return cached("cep:" + zipCode, () -> lookupAddress(zipCode));
    }

    static String normalizeZipCode(String raw) {
        String zip = raw == null ? "" : raw.replaceAll("[\\s.-]", "");
        if (!zip.matches("[0-9]{8}") || zip.equals("00000000"))
            throw new LookupException("LOOKUP_CEP_INVALID", LookupException.Kind.INVALID, "CEP inválido: informe os 8 dígitos");
        return zip;
    }

    private AddressLookup lookupAddress(String zipCode) {
        ProviderFailure lastFailure = null;
        boolean incomplete = false;
        for (CepProvider provider : cepProviders) {
            try {
                Optional<CepResult> found = provider.find(zipCode);
                if (found.isEmpty()) continue;
                CepResult result = found.get();
                if (blank(result.city()) || blank(result.state()) || !clean(result.state()).matches("[A-Za-z]{2}")) {
                    incomplete = true;
                    continue;
                }
                return new AddressLookup(zipCode, clip(clean(result.street()), 160), clip(clean(result.district()), 80), clip(clean(result.city()), 80),
                        clean(result.state()).toUpperCase(Locale.ROOT), ibge(result.ibgeCode()), blank(result.street()), provider.name());
            } catch (ProviderFailure failure) {
                log.warn("Consulta de CEP falhou em {} ({}): {}", provider.name(), failure.reason(), failure.getMessage());
                lastFailure = failure;
            }
        }
        if (lastFailure != null) throw unavailable("CEP", lastFailure);
        if (incomplete)
            throw new LookupException("LOOKUP_CEP_INCOMPLETE", LookupException.Kind.NOT_FOUND,
                    "O CEP foi encontrado, mas sem cidade/UF; preencha o endereço manualmente");
        throw new LookupException("LOOKUP_CEP_NOT_FOUND", LookupException.Kind.NOT_FOUND,
                "CEP não encontrado; confira o número ou preencha o endereço manualmente");
    }

    // ------------------------------------------------------------------ CNPJ

    public CompanyLookup company(String rawCnpj) {
        String cnpj = TaxIds.normalizeOrNull(rawCnpj);
        if (cnpj == null || !TaxIds.isValidCnpj(cnpj))
            throw new LookupException("LOOKUP_CNPJ_INVALID", LookupException.Kind.INVALID, "CNPJ inválido: confira os dígitos");
        return cached("cnpj:" + cnpj, () -> lookupCompany(cnpj));
    }

    private CompanyLookup lookupCompany(String cnpj) {
        Map<String, Object> data;
        try {
            data = cnpjProvider.find(cnpj).orElseThrow(() -> new LookupException("LOOKUP_CNPJ_NOT_FOUND", LookupException.Kind.NOT_FOUND,
                    "CNPJ não encontrado na base pública da Receita; preencha os dados manualmente"));
        } catch (ProviderFailure failure) {
            log.warn("Consulta de CNPJ {} falhou ({}): {}", TaxIds.redact(cnpj), failure.reason(), failure.getMessage());
            throw unavailable("CNPJ", failure);
        }
        CompanyLookup.Address address = companyAddress(data);
        boolean completed = false;
        if (address.incomplete() && address.zipCode() != null) {
            try {
                AddressLookup byZip = address(address.zipCode());
                address = new CompanyLookup.Address(address.zipCode(), address.streetType(), firstNonBlank(address.street(), byZip.street()),
                        address.number(), address.complement(), firstNonBlank(address.district(), byZip.district()),
                        firstNonBlank(address.city(), byZip.city()), firstNonBlank(address.state(), byZip.state()),
                        address.federalRevenueCityCode(), firstNonBlank(address.ibgeCode(), byZip.ibgeCode()));
                completed = true;
            } catch (LookupException zipFailure) {
                // Sem complemento: o operador completa à mão o que a Receita não informou.
            }
        }
        String cnaeCode = digits(text(data, "cnae_fiscal"));
        return new CompanyLookup(cnpj, clip(text(data, "razao_social"), 160), clip(text(data, "nome_fantasia"), 160), text(data, "descricao_situacao_cadastral"),
                date(text(data, "data_inicio_atividade")), cnaeCode, text(data, "cnae_fiscal_descricao"), address,
                phone(text(data, "ddd_telefone_1")), email(text(data, "email")), completed);
    }

    static CompanyLookup.Address companyAddress(Map<String, Object> data) {
        String zip = digits(text(data, "cep"));
        if (zip != null && (zip.length() != 8 || zip.equals("00000000"))) zip = null;
        String type = text(data, "descricao_tipo_de_logradouro");
        String street = text(data, "logradouro");
        if (street != null && type != null && !street.toUpperCase(Locale.ROOT).startsWith(type.toUpperCase(Locale.ROOT) + " "))
            street = type + " " + street;
        String state = text(data, "uf");
        if (state != null && !state.matches("[A-Za-z]{2}")) state = null;
        String number = text(data, "numero");
        return new CompanyLookup.Address(zip, type, clip(street, 160), clip(number, 20), clip(text(data, "complemento"), 80),
                clip(text(data, "bairro"), 80), clip(text(data, "municipio"), 80),
                state == null ? null : state.toUpperCase(Locale.ROOT), digits(text(data, "codigo_municipio")), ibge(text(data, "codigo_municipio_ibge")));
    }

    // ------------------------------------------------------------------ apoio

    private static LookupException unavailable(String what, ProviderFailure failure) {
        if (failure.reason() == ProviderFailure.Reason.RATE_LIMITED)
            return new LookupException("LOOKUP_RATE_LIMITED", LookupException.Kind.RATE_LIMITED,
                    "Muitas consultas de " + what + " em pouco tempo; aguarde um instante ou preencha manualmente");
        return new LookupException("LOOKUP_UNAVAILABLE", LookupException.Kind.UNAVAILABLE,
                "Consulta de " + what + " indisponível no momento; preencha os dados manualmente");
    }

    @SuppressWarnings("unchecked")
    private <T> T cached(String key, Supplier<T> loader) {
        Instant now = clock.instant();
        synchronized (cache) {
            Cached<?> hit = cache.get(key);
            if (hit != null && hit.expiresAt().isAfter(now)) return (T) hit.value();
        }
        T value = loader.get();
        synchronized (cache) {
            cache.put(key, new Cached<>(value, now.plus(cacheTtl)));
        }
        return value;
    }

    static String text(Map<String, Object> data, String key) {
        Object value = data.get(key);
        if (value == null) return null;
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    /**
     * Cabe no limite do cadastro (logradouro 160, número 20, complemento/bairro/cidade 80, nome 160). A Receita às vezes
     * devolve complementos longos; sem o corte o operador não conseguiria salvar o que foi preenchido.
     */
    static String clip(String value, int max) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max).trim();
    }

    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }

    private static boolean blank(String value) { return value == null || value.isBlank(); }

    private static String firstNonBlank(String preferred, String fallback) { return blank(preferred) ? clean(fallback) : preferred; }

    private static String digits(String value) {
        if (value == null) return null;
        String digits = value.replaceAll("[^0-9]", "");
        return digits.isEmpty() ? null : digits;
    }

    private static String ibge(String value) {
        String digits = digits(value);
        return digits != null && digits.length() == 7 ? digits : null;
    }

    /** {@code ddd_telefone_1} vem como "3432221111" ou "34 32221111"; fora de 10–11 dígitos é descartado. */
    static String phone(String value) {
        String digits = digits(value);
        return digits != null && digits.length() >= 10 && digits.length() <= 11 ? digits : null;
    }

    static String email(String value) {
        if (value == null) return null;
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.length() <= 254 && normalized.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") ? normalized : null;
    }

    private static LocalDate date(String value) {
        if (value == null) return null;
        try {
            return LocalDate.parse(value.length() > 10 ? value.substring(0, 10) : value);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}
