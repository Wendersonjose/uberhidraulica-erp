package br.com.uberhidraulica.erp.crm.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** BUG-004: a busca casa o documento com ou sem máscara, inclusive o CNPJ alfanumérico. */
class CustomerSearchDocumentTest {
    private static CustomerSearch search(String text) { return new CustomerSearch(text, null, null, 0, 20); }

    @Test
    void maskedAndUnmaskedDocumentsSearchTheSameStoredValue() {
        assertThat(search("529.982.247-25").documentTerm()).isEqualTo("52998224725");
        assertThat(search("52998224725").documentTerm()).isEqualTo("52998224725");
        assertThat(search("11.222.333/0001-81").documentTerm()).isEqualTo("11222333000181");
        assertThat(search("529.982").documentTerm()).isEqualTo("529982");
    }

    @Test
    void alphanumericCnpjIsSearchedInUpperCase() {
        assertThat(search("00.000.000/e08g-12").documentTerm()).isEqualTo("00000000E08G12");
    }

    @Test
    void plainNamesDoNotSearchDocuments() {
        assertThat(search("Maria da Silva").documentTerm()).isNull();
        assertThat(search("Oficina & Cia").documentTerm()).isNull();
    }

    @Test
    void phoneSearchStillUsesDigitsOnly() {
        assertThat(search("(34) 99999-0000").digits()).isEqualTo("34999990000");
    }
}
