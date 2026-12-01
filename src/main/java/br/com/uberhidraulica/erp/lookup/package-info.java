/**
 * Consultas cadastrais públicas (BUG-002/BUG-003): CNPJ na BrasilAPI e CEP na BrasilAPI com ViaCEP de reserva.
 *
 * <p>O navegador nunca fala com o provedor: a CSP de produção só permite {@code connect-src 'self'}, e passar pelo
 * backend deixa os endereços dos provedores fixos em configuração, com timeout, reserva e mensagens próprias. Só
 * CNPJ e CEP saem daqui — CPF nunca é enviado a serviço externo. Documento completo não vai para log.</p>
 *
 * <p>É apoio ao preenchimento: falha de provedor nunca impede o cadastro manual, e nada é gravado por este módulo.</p>
 */
@org.springframework.modulith.ApplicationModule(displayName = "Consultas cadastrais (CNPJ e CEP)", allowedDependencies = {"iam", "shared"})
package br.com.uberhidraulica.erp.lookup;
