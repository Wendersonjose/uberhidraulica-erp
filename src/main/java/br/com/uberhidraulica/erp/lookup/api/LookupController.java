package br.com.uberhidraulica.erp.lookup.api;

import br.com.uberhidraulica.erp.lookup.application.RegistryLookupService;
import br.com.uberhidraulica.erp.lookup.domain.AddressLookup;
import br.com.uberhidraulica.erp.lookup.domain.CompanyLookup;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Consultas para preencher cadastro de cliente e de fornecedor. Exige quem pode cadastrar um ou outro; só leitura,
 * nada é gravado. CPF não tem rota aqui: não sai do sistema.
 */
@RestController
public class LookupController {
    private static final String CAN_REGISTER = "@iamAuthorization.hasPermission(authentication, 'CRM_MANAGE')"
            + " or @iamAuthorization.hasPermission(authentication, 'PURCHASE_SUPPLIER_MANAGE')";

    private final RegistryLookupService lookups;

    public LookupController(RegistryLookupService lookups) { this.lookups = lookups; }

    @GetMapping("/api/lookups/cnpj/{cnpj}")
    @PreAuthorize(CAN_REGISTER)
    CompanyLookup company(@PathVariable String cnpj) { return lookups.company(cnpj); }

    @GetMapping("/api/lookups/cep/{zipCode}")
    @PreAuthorize(CAN_REGISTER)
    AddressLookup address(@PathVariable String zipCode) { return lookups.address(zipCode); }
}
