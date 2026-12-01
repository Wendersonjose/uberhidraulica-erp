-- BUG-004 (1/2): cliente PJ passa a aceitar o CNPJ alfanumérico (IN RFB 2.229/2024, NT Conjunta 2025.001), como o
-- fornecedor já aceita desde a V22: 12 posições alfanuméricas em maiúsculas seguidas de 2 dígitos verificadores.
-- O documento continua armazenado sem máscara; CPF segue com 11 dígitos. A coluna já é VARCHAR(14) e a unicidade
-- (uq_crm_customer_document) não muda. Dados existentes só têm dígitos e já satisfazem a nova regra.
--
-- Versão 27.1, e não 28: a main já usa V28–V32 (TASK-0024, ainda não publicadas). Em produção (última = V27) esta
-- migration roda antes delas na ordem natural do Flyway. Bancos de desenvolvimento que já aplicaram V28+ precisam
-- de spring.flyway.out-of-order=true uma vez, ou de um banco novo.
ALTER TABLE crm.customer DROP CONSTRAINT ck_crm_customer_document;
ALTER TABLE crm.customer ADD CONSTRAINT ck_crm_customer_document CHECK (
    document IS NULL OR
    (person_type = 'PF' AND document ~ '^[0-9]{11}$') OR
    (person_type = 'PJ' AND document ~ '^[0-9A-Z]{12}[0-9]{2}$')
);

-- Evidência da decisão pública do orçamento: quem aprova em nome de uma PJ pode informar CNPJ alfanumérico.
-- Comprimentos (ck_quote_submission_document_length) não mudam; só o conjunto de caracteres. Decisão interna
-- (V15) continua sem documento.
ALTER TABLE workshop.quote_decision_submission DROP CONSTRAINT ck_quote_submission_document_digits;
-- Só o conjunto de caracteres: o comprimento continua com ck_quote_submission_document_length (11 ou 14).
ALTER TABLE workshop.quote_decision_submission ADD CONSTRAINT ck_quote_submission_document_digits CHECK (
    document_number IS NULL OR
    (document_type = 'CPF' AND document_number ~ '^[0-9]+$') OR
    (document_type = 'CNPJ' AND document_number ~ '^[0-9A-Z]*[0-9]{2}$')
);
