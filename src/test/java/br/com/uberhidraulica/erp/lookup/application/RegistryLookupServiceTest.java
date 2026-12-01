package br.com.uberhidraulica.erp.lookup.application;

import br.com.uberhidraulica.erp.lookup.application.LookupProviders.CepProvider;
import br.com.uberhidraulica.erp.lookup.application.LookupProviders.CepResult;
import br.com.uberhidraulica.erp.lookup.application.LookupProviders.CnpjProvider;
import br.com.uberhidraulica.erp.lookup.application.LookupProviders.ProviderFailure;
import br.com.uberhidraulica.erp.lookup.domain.LookupException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BUG-002 e BUG-003: mapeamento, complemento pelo CEP, reserva e erros — provedores simulados, dados sintéticos. */
class RegistryLookupServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    private final AtomicInteger cnpjCalls = new AtomicInteger();
    private final List<String> cepCalls = new ArrayList<>();

    private static Map<String, Object> company() {
        Map<String, Object> data = new HashMap<>();
        data.put("cnpj", "11222333000181");
        data.put("razao_social", "EMPRESA SINTETICA LTDA");
        data.put("nome_fantasia", "SINTETICA");
        data.put("descricao_situacao_cadastral", "ATIVA");
        data.put("data_inicio_atividade", "2015-03-10");
        data.put("cnae_fiscal", 4530703);
        data.put("cnae_fiscal_descricao", "Comércio a varejo de peças");
        data.put("descricao_tipo_de_logradouro", "RUA");
        data.put("logradouro", "DAS FLORES");
        data.put("numero", "123");
        data.put("complemento", "SALA 2");
        data.put("bairro", "CENTRO");
        data.put("cep", "38400000");
        data.put("uf", "MG");
        data.put("municipio", "UBERLANDIA");
        data.put("codigo_municipio", 5403);
        data.put("codigo_municipio_ibge", 3170206);
        data.put("ddd_telefone_1", "34 32221111");
        data.put("email", "CONTATO@SINTETICA.COM.BR");
        return data;
    }

    private CnpjProvider cnpj(Function<String, Optional<Map<String, Object>>> behavior) {
        return value -> { cnpjCalls.incrementAndGet(); return behavior.apply(value); };
    }

    private CepProvider cep(String name, Function<String, Optional<CepResult>> behavior) {
        return new CepProvider() {
            public String name() { return name; }

            public Optional<CepResult> find(String zipCode) { cepCalls.add(name + ":" + zipCode); return behavior.apply(zipCode); }
        };
    }

    private static Optional<CepResult> uberlandia(String zip) {
        return Optional.of(new CepResult(zip, "Avenida João Naves de Ávila", "Santa Mônica", "Uberlândia", "MG", "3170206"));
    }

    private RegistryLookupService service(CnpjProvider cnpj, CepProvider... ceps) {
        return new RegistryLookupService(cnpj, List.of(ceps), CLOCK, Duration.ofMinutes(30));
    }

    private static ProviderFailure down() { return new ProviderFailure(ProviderFailure.Reason.UNAVAILABLE, "timeout"); }

    // ------------------------------------------------------------------ CNPJ

    @Test
    void cnpjFillsEveryAvailableField() {
        var result = service(cnpj(v -> Optional.of(company()))).company("11.222.333/0001-81");
        assertThat(result.cnpj()).isEqualTo("11222333000181");
        assertThat(result.legalName()).isEqualTo("EMPRESA SINTETICA LTDA");
        assertThat(result.tradeName()).isEqualTo("SINTETICA");
        assertThat(result.registrationStatus()).isEqualTo("ATIVA");
        assertThat(result.openingDate()).isEqualTo(LocalDate.of(2015, 3, 10));
        assertThat(result.mainCnaeCode()).isEqualTo("4530703");
        assertThat(result.phone()).isEqualTo("3432221111");
        assertThat(result.email()).isEqualTo("contato@sintetica.com.br");
        var address = result.address();
        assertThat(address.zipCode()).isEqualTo("38400000");
        assertThat(address.street()).isEqualTo("RUA DAS FLORES");
        assertThat(address.number()).isEqualTo("123");
        assertThat(address.complement()).isEqualTo("SALA 2");
        assertThat(address.district()).isEqualTo("CENTRO");
        assertThat(address.city()).isEqualTo("UBERLANDIA");
        assertThat(address.state()).isEqualTo("MG");
        assertThat(address.federalRevenueCityCode()).isEqualTo("5403");
        assertThat(address.ibgeCode()).isEqualTo("3170206");
        assertThat(result.addressCompletedFromZipCode()).isFalse();
    }

    @Test
    void cnpjWithoutMaskAndPartiallyMaskedAreAccepted() {
        var service = service(cnpj(v -> Optional.of(company())));
        assertThat(service.company("11222333000181").cnpj()).isEqualTo("11222333000181");
        assertThat(service.company("112223330001-81").cnpj()).isEqualTo("11222333000181");
    }

    @Test
    void streetTypeIsNotDuplicatedWhenAlreadyInTheStreet() {
        var data = company();
        data.put("logradouro", "RUA DAS FLORES");
        assertThat(RegistryLookupService.companyAddress(data).street()).isEqualTo("RUA DAS FLORES");
    }

    @Test
    void incompleteAddressIsCompletedFromTheZipCodeKeepingNumberAndComplement() {
        var data = company();
        data.remove("logradouro");
        data.remove("descricao_tipo_de_logradouro");
        data.put("bairro", "");
        var result = service(cnpj(v -> Optional.of(data)), cep("BRASILAPI", RegistryLookupServiceTest::uberlandia)).company("11222333000181");
        assertThat(result.addressCompletedFromZipCode()).isTrue();
        assertThat(result.address().street()).isEqualTo("Avenida João Naves de Ávila");
        assertThat(result.address().district()).isEqualTo("Santa Mônica");
        assertThat(result.address().city()).isEqualTo("UBERLANDIA");
        assertThat(result.address().number()).isEqualTo("123");
        assertThat(result.address().complement()).isEqualTo("SALA 2");
    }

    @Test
    void incompleteResponseWithoutZipCodeIsReturnedAsIs() {
        var data = company();
        data.remove("cep");
        data.remove("bairro");
        data.remove("email");
        var result = service(cnpj(v -> Optional.of(data))).company("11222333000181");
        assertThat(result.address().district()).isNull();
        assertThat(result.email()).isNull();
        assertThat(cepCalls).isEmpty();
    }

    @Test
    void alphanumericCnpjIsQueriedInUpperCase() {
        List<String> asked = new ArrayList<>();
        service(cnpj(v -> { asked.add(v); return Optional.of(company()); })).company("00.000.000/e08g-12");
        assertThat(asked).containsExactly("00000000E08G12");
    }

    @Test
    void invalidCnpjNeverReachesTheProvider() {
        var service = service(cnpj(v -> Optional.of(company())));
        assertThatThrownBy(() -> service.company("11.222.333/0001-82")).extracting("code").isEqualTo("LOOKUP_CNPJ_INVALID");
        assertThatThrownBy(() -> service.company("11.222")).extracting("code").isEqualTo("LOOKUP_CNPJ_INVALID");
        assertThatThrownBy(() -> service.company("52998224725")).extracting("code").isEqualTo("LOOKUP_CNPJ_INVALID");
        assertThat(cnpjCalls).hasValue(0);
    }

    @Test
    void unknownCnpjIsNotFound() {
        assertThatThrownBy(() -> service(cnpj(v -> Optional.empty())).company("11222333000181"))
                .isInstanceOfSatisfying(LookupException.class, e -> assertThat(e.kind()).isEqualTo(LookupException.Kind.NOT_FOUND));
    }

    @Test
    void providerOutageAndRateLimitAreReportedSoTheOperatorFillsManually() {
        assertThatThrownBy(() -> service(cnpj(v -> { throw down(); })).company("11222333000181"))
                .isInstanceOfSatisfying(LookupException.class, e -> {
                    assertThat(e.kind()).isEqualTo(LookupException.Kind.UNAVAILABLE);
                    assertThat(e.getMessage()).contains("manualmente");
                });
        assertThatThrownBy(() -> service(cnpj(v -> { throw new ProviderFailure(ProviderFailure.Reason.RATE_LIMITED, "429"); }))
                .company("11222333000181"))
                .isInstanceOfSatisfying(LookupException.class, e -> assertThat(e.kind()).isEqualTo(LookupException.Kind.RATE_LIMITED));
    }

    @Test
    void repeatedQueryIsServedFromCache() {
        var service = service(cnpj(v -> Optional.of(company())));
        service.company("11222333000181");
        service.company("11.222.333/0001-81");
        assertThat(cnpjCalls).hasValue(1);
    }

    // ------------------------------------------------------------------ CEP

    @Test
    void zipCodeWithOrWithoutHyphenAndLeadingZero() {
        var service = service(cnpj(v -> Optional.empty()), cep("BRASILAPI", RegistryLookupServiceTest::uberlandia));
        assertThat(service.address("38400-000").zipCode()).isEqualTo("38400000");
        assertThat(service.address("01001000").zipCode()).isEqualTo("01001000");
        assertThat(service.address("01001-000").city()).isEqualTo("Uberlândia");
        assertThat(cepCalls).containsExactly("BRASILAPI:38400000", "BRASILAPI:01001000");
    }

    @Test
    void invalidZipCodeIsRejectedWithoutCallingProviders() {
        var service = service(cnpj(v -> Optional.empty()), cep("BRASILAPI", RegistryLookupServiceTest::uberlandia));
        for (String invalid : new String[]{"3840000", "384000000", "38400-00A", "00000-000", ""})
            assertThatThrownBy(() -> service.address(invalid)).extracting("code").isEqualTo("LOOKUP_CEP_INVALID");
        assertThat(cepCalls).isEmpty();
    }

    @Test
    void fallbackProviderAnswersWhenThePrimaryFails() {
        var result = service(cnpj(v -> Optional.empty()), cep("BRASILAPI", z -> { throw down(); }),
                cep("VIACEP", RegistryLookupServiceTest::uberlandia)).address("38400-000");
        assertThat(result.provider()).isEqualTo("VIACEP");
        assertThat(result.ibgeCode()).isEqualTo("3170206");
    }

    @Test
    void fallbackProviderIsAlsoAskedWhenThePrimaryDoesNotKnowTheZipCode() {
        var result = service(cnpj(v -> Optional.empty()), cep("BRASILAPI", z -> Optional.empty()),
                cep("VIACEP", RegistryLookupServiceTest::uberlandia)).address("38400000");
        assertThat(result.provider()).isEqualTo("VIACEP");
    }

    @Test
    void unknownZipCodeInEveryProviderIsNotFound() {
        assertThatThrownBy(() -> service(cnpj(v -> Optional.empty()), cep("BRASILAPI", z -> Optional.empty()),
                cep("VIACEP", z -> Optional.empty())).address("99999999")).extracting("code").isEqualTo("LOOKUP_CEP_NOT_FOUND");
    }

    @Test
    void everyProviderDownIsUnavailable() {
        assertThatThrownBy(() -> service(cnpj(v -> Optional.empty()), cep("BRASILAPI", z -> { throw down(); }),
                cep("VIACEP", z -> { throw down(); })).address("38400000")).extracting("code").isEqualTo("LOOKUP_UNAVAILABLE");
    }

    @Test
    void incompleteAnswerWithoutCityFallsBackAndThenIsReported() {
        var incomplete = cep("BRASILAPI", z -> Optional.of(new CepResult(z, "Rua X", "Centro", null, null, null)));
        assertThat(service(cnpj(v -> Optional.empty()), incomplete, cep("VIACEP", RegistryLookupServiceTest::uberlandia))
                .address("38400000").provider()).isEqualTo("VIACEP");
        assertThatThrownBy(() -> service(cnpj(v -> Optional.empty()), incomplete).address("38400000"))
                .extracting("code").isEqualTo("LOOKUP_CEP_INCOMPLETE");
    }

    @Test
    void genericCityZipCodeHasNoStreetAndIsFlagged() {
        var result = service(cnpj(v -> Optional.empty()),
                cep("BRASILAPI", z -> Optional.of(new CepResult(z, "", "", "Monte Alegre de Minas", "mg", null)))).address("38420000");
        assertThat(result.generic()).isTrue();
        assertThat(result.street()).isNull();
        assertThat(result.state()).isEqualTo("MG");
    }

    @Test
    void phoneAndEmailOutsideTheExpectedShapeAreDropped() {
        assertThat(RegistryLookupService.phone("3432")).isNull();
        assertThat(RegistryLookupService.phone("(34) 3222-1111")).isEqualTo("3432221111");
        assertThat(RegistryLookupService.email("sem-arroba")).isNull();
    }

    @Test
    void longTextsFromTheFederalRevenueAreClippedToTheRegistrationLimits() {
        var data = company();
        data.put("complemento", "ANDAR " + "X".repeat(120));
        data.put("numero", "1".repeat(30));
        var address = service(cnpj(v -> Optional.of(data))).company("11222333000181").address();
        assertThat(address.complement()).hasSize(80).startsWith("ANDAR ");
        assertThat(address.number()).hasSize(20);
    }
}
