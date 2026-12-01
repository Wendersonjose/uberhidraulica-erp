package br.com.uberhidraulica.erp.shared.document;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** BUG-004: CPF e CNPJ (numérico e alfanumérico) aceitos com qualquer máscara, armazenados sem ela. Dados sintéticos. */
class TaxIdsTest {

    @ParameterizedTest
    @ValueSource(strings = {"52998224725", "529.982.247-25", "529982247-25", "529.982.24725", " 529 982 247 25 "})
    void cpfInAnyFormatNormalizesToDigits(String typed) {
        assertThat(TaxIds.normalize(typed)).isEqualTo("52998224725");
        assertThat(TaxIds.isValidCpf(typed)).isTrue();
        assertThat(TaxIds.format(typed)).isEqualTo("529.982.247-25");
    }

    @ParameterizedTest
    @ValueSource(strings = {"11222333000181", "11.222.333/0001-81", "11222333/0001-81", "112223330001-81"})
    void numericCnpjInAnyFormatNormalizesToDigits(String typed) {
        assertThat(TaxIds.normalize(typed)).isEqualTo("11222333000181");
        assertThat(TaxIds.isValidCnpj(typed)).isTrue();
        assertThat(TaxIds.format(typed)).isEqualTo("11.222.333/0001-81");
        assertThat(TaxIds.isAlphanumericCnpj(typed)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"00.000.000/E08G-12", "00000000E08G12", "00000000e08g12", "12.ABC.345/01DE-35", "12abc34501de35"})
    void alphanumericCnpjKeepsItsLettersInUpperCase(String typed) {
        String normalized = TaxIds.normalize(typed);
        assertThat(normalized).hasSize(14).isUpperCase();
        assertThat(TaxIds.isValidCnpj(typed)).isTrue();
        assertThat(TaxIds.isAlphanumericCnpj(typed)).isTrue();
    }

    @Test
    void alphanumericCnpjIsFormattedWithTheUsualMask() {
        assertThat(TaxIds.format("00000000e08g12")).isEqualTo("00.000.000/E08G-12");
    }

    @Test
    void leadingZerosArePreserved() {
        assertThat(TaxIds.normalize("012.345.678-90")).isEqualTo("01234567890");
        assertThat(TaxIds.isValidCpf("012.345.678-90")).isTrue();
        assertThat(TaxIds.normalize("01.637.003/0001-01")).isEqualTo("01637003000101");
    }

    @Test
    void wrongCheckDigitsAndRepeatedDigitsAreInvalid() {
        assertThat(TaxIds.isValidCpf("52998224726")).isFalse();
        assertThat(TaxIds.isValidCpf("11111111111")).isFalse();
        assertThat(TaxIds.isValidCnpj("11222333000182")).isFalse();
        assertThat(TaxIds.isValidCnpj("00000000E08G13")).isFalse();
        assertThat(TaxIds.isValidCnpj("00000000000000")).isFalse();
    }

    @Test
    void lettersInTheCheckDigitsAreInvalid() {
        assertThat(TaxIds.isValidCnpj("00000000E08G1A")).isFalse();
    }

    @Test
    void unexpectedCharactersAreRejectedInsteadOfSilentlyRemoved() {
        assertThatThrownBy(() -> TaxIds.normalize("529#982.247-25")).isInstanceOf(TaxIds.InvalidCharacterException.class);
        assertThatThrownBy(() -> TaxIds.normalize("11_222_333_0001_81")).isInstanceOf(TaxIds.InvalidCharacterException.class);
        assertThat(TaxIds.normalizeOrNull("529#982")).isNull();
        assertThat(TaxIds.isValidCpf("529#98224725")).isFalse();
    }

    @Test
    void blankIsAbsent() {
        assertThat(TaxIds.normalize(null)).isNull();
        assertThat(TaxIds.normalize("   ")).isNull();
        assertThat(TaxIds.normalize("..-/")).isNull();
    }

    @Test
    void redactKeepsOnlyTheLastTwoCharacters() {
        assertThat(TaxIds.redact("11.222.333/0001-81")).isEqualTo("************81");
    }
}
