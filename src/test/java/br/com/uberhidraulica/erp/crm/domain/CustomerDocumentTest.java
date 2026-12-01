package br.com.uberhidraulica.erp.crm.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BUG-004 no cadastro de clientes: documento normalizado, conferido e compatível com o CNPJ alfanumérico. */
class CustomerDocumentTest {
    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    private static Customer pf(String document) {
        return Customer.create(Customer.PersonType.PF, "Cliente Sintético", document, "34999990000", null, null, NOW);
    }

    private static Customer pj(String document) {
        return Customer.create(Customer.PersonType.PJ, "Empresa Sintética Ltda", document, "3432221111", null, null, NOW);
    }

    @Test
    void cpfWithOrWithoutMaskIsStoredAsDigits() {
        assertThat(pf("529.982.247-25").document()).isEqualTo("52998224725");
        assertThat(pf("529982247-25").document()).isEqualTo("52998224725");
        assertThat(pf("52998224725").document()).isEqualTo("52998224725");
    }

    @Test
    void cpfStartingWithZeroKeepsTheZero() {
        assertThat(pf("012.345.678-90").document()).isEqualTo("01234567890");
    }

    @Test
    void numericAndAlphanumericCnpjAreAccepted() {
        assertThat(pj("11.222.333/0001-81").document()).isEqualTo("11222333000181");
        assertThat(pj("112223330001-81").document()).isEqualTo("11222333000181");
        assertThat(pj("00.000.000/e08g-12").document()).isEqualTo("00000000E08G12");
    }

    @Test
    void invalidCheckDigitsAreRejected() {
        assertThatThrownBy(() -> pf("529.982.247-26")).extracting("code").isEqualTo("CUSTOMER_DOCUMENT_INVALID");
        assertThatThrownBy(() -> pj("11.222.333/0001-82")).extracting("code").isEqualTo("CUSTOMER_DOCUMENT_INVALID");
    }

    @Test
    void documentOfTheWrongPersonTypeIsRejected() {
        assertThatThrownBy(() -> pf("11222333000181")).extracting("code").isEqualTo("INVALID_CUSTOMER");
        assertThatThrownBy(() -> pj("52998224725")).extracting("code").isEqualTo("INVALID_CUSTOMER");
        assertThatThrownBy(() -> pf("5299822472A")).extracting("code").isEqualTo("INVALID_CUSTOMER");
    }

    @Test
    void unexpectedCharactersAreRejected() {
        assertThatThrownBy(() -> pf("529#982.247-25")).hasMessageContaining("caracteres inválidos");
    }

    @Test
    void blankDocumentMeansNoDocument() {
        assertThat(pf("  ").document()).isNull();
        assertThat(pf(null).document()).isNull();
    }

    /** Cadastro antigo com documento sem dígito válido continua editável enquanto o documento não muda. */
    @Test
    void legacyInvalidDocumentDoesNotBlockEditingOtherFields() {
        Customer legacy = new Customer(UUID.randomUUID(), Customer.PersonType.PF, "Antigo", "12345678901", "34999990000", null, null,
                Customer.Status.ACTIVE, NOW, NOW);
        Customer edited = legacy.update(Customer.PersonType.PF, "Antigo Renomeado", "123.456.789-01", "34999990000", null, null, NOW);
        assertThat(edited.name()).isEqualTo("Antigo Renomeado");
        assertThat(edited.document()).isEqualTo("12345678901");
        assertThatThrownBy(() -> legacy.update(Customer.PersonType.PF, "Antigo", "12345678902", "34999990000", null, null, NOW))
                .extracting("code").isEqualTo("CUSTOMER_DOCUMENT_INVALID");
    }
}
