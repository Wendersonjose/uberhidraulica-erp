package br.com.uberhidraulica.erp.lookup;

import br.com.uberhidraulica.erp.lookup.application.RegistryLookupService;
import br.com.uberhidraulica.erp.lookup.domain.AddressLookup;
import br.com.uberhidraulica.erp.lookup.domain.LookupException;
import br.com.uberhidraulica.erp.support.ApiSessions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Rotas de consulta CNPJ/CEP (BUG-002/003): autenticação, permissão de cadastro e tradução dos erros para HTTP.
 * O serviço é simulado — nenhuma chamada sai para a BrasilAPI ou o ViaCEP durante o teste.
 */
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class LookupIntegrationTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @DynamicPropertySource
    static void bootstrap(DynamicPropertyRegistry properties) {
        properties.add("IAM_BOOTSTRAP_OWNER_NAME", () -> "Owner Lookup");
        properties.add("IAM_BOOTSTRAP_OWNER_EMAIL", () -> "owner-lookup@example.test");
        properties.add("IAM_BOOTSTRAP_OWNER_PASSWORD", () -> "lookup-bootstrap-password");
    }

    @Autowired MockMvc mvc;
    @MockitoBean RegistryLookupService lookups;

    private ApiSessions api;
    private ApiSessions.Session owner;

    @BeforeEach
    void sessions() throws Exception {
        api = new ApiSessions(mvc, "lookup-operational-password");
        owner = api.owner("owner-lookup@example.test", "lookup-bootstrap-password");
    }

    @Test
    void anonymousIsRejected() throws Exception {
        mvc.perform(get("/api/lookups/cep/38400000")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/lookups/cnpj/11222333000181")).andExpect(status().isUnauthorized());
        verify(lookups, never()).address(anyString());
    }

    @Test
    void profileWithoutRegistrationPermissionIsForbidden() throws Exception {
        var finance = api.user(owner, "finance-lookup@example.test", "GERENTE_FINANCEIRO");
        api.read(finance, "/api/lookups/cep/38400000").andExpect(status().isForbidden());
        api.read(finance, "/api/lookups/cnpj/11222333000181").andExpect(status().isForbidden());
        verify(lookups, never()).company(anyString());
    }

    @Test
    void ownerGetsTheAddressAndErrorsKeepTheirMeaning() throws Exception {
        when(lookups.address("38400-000")).thenReturn(new AddressLookup("38400000", "Rua X", "Centro", "Uberlândia", "MG", "3170206", false, "VIACEP"));
        api.read(owner, "/api/lookups/cep/38400-000").andExpect(status().isOk())
                .andExpect(jsonPath("$.city").value("Uberlândia")).andExpect(jsonPath("$.provider").value("VIACEP"));

        when(lookups.address("99999999")).thenThrow(new LookupException("LOOKUP_CEP_NOT_FOUND", LookupException.Kind.NOT_FOUND, "CEP não encontrado"));
        api.read(owner, "/api/lookups/cep/99999999").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LOOKUP_CEP_NOT_FOUND"));

        when(lookups.company("11222333000181")).thenThrow(new LookupException("LOOKUP_UNAVAILABLE", LookupException.Kind.UNAVAILABLE, "indisponível"));
        api.read(owner, "/api/lookups/cnpj/11222333000181").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("LOOKUP_UNAVAILABLE"));

        when(lookups.company("123")).thenThrow(new LookupException("LOOKUP_CNPJ_INVALID", LookupException.Kind.INVALID, "CNPJ inválido"));
        api.read(owner, "/api/lookups/cnpj/123").andExpect(status().isBadRequest());

        when(lookups.address("11111111")).thenThrow(new LookupException("LOOKUP_RATE_LIMITED", LookupException.Kind.RATE_LIMITED, "limite"));
        api.read(owner, "/api/lookups/cep/11111111").andExpect(status().isTooManyRequests());
    }
}
