package br.com.uberhidraulica.erp.lookup.domain;

import java.time.LocalDate;

/**
 * Dados públicos de um CNPJ (BrasilAPI), no vocabulário do cadastro. Campos ausentes vêm nulos; nada é inventado
 * (por exemplo, inscrição estadual não existe nesta fonte e não aparece aqui).
 *
 * @param address                    endereço do estabelecimento; {@code street} já vem com o tipo de logradouro
 * @param addressCompletedFromZipCode o endereço da Receita estava incompleto e os campos ausentes vieram do CEP
 */
public record CompanyLookup(String cnpj, String legalName, String tradeName, String registrationStatus, LocalDate openingDate,
                            String mainCnaeCode, String mainCnaeDescription, Address address, String phone, String email,
                            boolean addressCompletedFromZipCode) {

    /**
     * @param federalRevenueCityCode código do município na tabela da Receita Federal (SIAFI), diferente do IBGE
     * @param ibgeCode               código IBGE, só quando a fonte informa
     */
    public record Address(String zipCode, String streetType, String street, String number, String complement, String district,
                          String city, String state, String federalRevenueCityCode, String ibgeCode) {

        public boolean incomplete() { return blank(street) || blank(district) || blank(city) || blank(state); }

        private static boolean blank(String value) { return value == null || value.isBlank(); }
    }
}
