-- =====================================================================================================
-- PR #41 — compatibilidade da V27_1 com o histórico REAL do Flyway em produção. SOMENTE LEITURA.
-- Supabase › SQL Editor. Transação READ ONLY; termina em ROLLBACK. Nada é gravado.
-- O histórico do ERP fica em erp_meta (application-supabase.yml). Checksums esperados calculados pelo Flyway 12
-- sobre os arquivos de release/supabase-cloud (V1–V27), idênticos aos desta branch (nenhum V*.sql existente mudou).
-- =====================================================================================================
BEGIN TRANSACTION READ ONLY;

-- 1. ESPERADO: última versão = 27, nenhuma falha, nenhuma 27.1 nem 28+ aplicada.
SELECT installed_rank, version, description, success, installed_on
FROM erp_meta.flyway_schema_history
ORDER BY installed_rank DESC
LIMIT 5;

-- 2. ESPERADO: 0 linhas. Qualquer linha aqui é divergência (migration ausente, a mais ou checksum diferente).
WITH esperado(version, checksum) AS (VALUES
  ('1', 1645349442), ('2', 301389362), ('3', -1943109951), ('4', -1980276369), ('5', -116478762), ('6', 1160546467),
  ('7', -546729099), ('8', 409467501), ('9', 292253177), ('10', 1721318020), ('11', 898794538), ('12', 2020134194),
  ('13', 1813738842), ('14', 543290807), ('15', 818684622), ('16', -1143238881), ('17', 1338142878), ('18', 199924472),
  ('19', 24455781), ('20', -2037772319), ('21', -1880082323), ('22', -1547615890), ('23', 516058355), ('24', -1107371759),
  ('25', -1697917667), ('26', 1201619518), ('27', -1892779971)
), aplicado AS (
  SELECT version, checksum, success FROM erp_meta.flyway_schema_history WHERE version IS NOT NULL
)
SELECT coalesce(e.version, a.version) AS versao,
       CASE WHEN a.version IS NULL THEN 'AUSENTE EM PRODUÇÃO'
            WHEN e.version IS NULL THEN 'APLICADA EM PRODUÇÃO E FORA DA RELEASE'
            WHEN NOT a.success THEN 'FALHOU'
            ELSE 'CHECKSUM DIFERENTE' END AS problema,
       e.checksum AS esperado, a.checksum AS em_producao
FROM esperado e FULL JOIN aplicado a ON a.version = e.version
WHERE a.version IS NULL OR e.version IS NULL OR NOT a.success OR a.checksum IS DISTINCT FROM e.checksum
ORDER BY 1;

-- 3. ESPERADO: as duas restrições que a V27_1 substitui existem com estes nomes (senão o DROP CONSTRAINT falha).
SELECT conrelid::regclass AS tabela, conname, pg_get_constraintdef(oid) AS definicao
FROM pg_constraint
WHERE conname IN ('ck_crm_customer_document', 'ck_quote_submission_document_digits')
ORDER BY 1;

-- 4. ESPERADO: 0 e 0. Documentos fora do formato armazenado (só dígitos / alfanumérico em maiúsculas sem máscara).
SELECT count(*) FILTER (WHERE document !~ '^[0-9]{11}$' AND document !~ '^[0-9A-Z]{12}[0-9]{2}$') AS clientes_fora_do_formato,
       (SELECT count(*) FROM purchasing.supplier
         WHERE document IS NOT NULL AND document !~ '^[0-9]{11}$' AND document !~ '^[0-9A-Z]{12}[0-9]{2}$') AS fornecedores_fora_do_formato
FROM crm.customer WHERE document IS NOT NULL;

-- 5. INFORMATIVO: clientes com documento sem dígito verificador válido (continuam editáveis; só não podem TROCAR
--    para outro documento inválido). Só a contagem por tipo — sem expor documentos.
WITH d AS (
  SELECT person_type, document,
         CASE WHEN person_type = 'PF' AND document ~ '^[0-9]{11}$' THEN
           (WITH p AS (SELECT array_agg(substr(document, i, 1)::int ORDER BY i) a FROM generate_series(1, 11) i)
            SELECT ((SELECT sum(a[i] * (11 - i)) FROM p, generate_series(1, 9) i) * 10 % 11 % 10) = a[10]
               AND ((SELECT sum(a[i] * (12 - i)) FROM p, generate_series(1, 10) i) * 10 % 11 % 10) = a[11]
               AND document !~ '^(.)\1{10}$' FROM p)
         END AS cpf_valido
  FROM crm.customer WHERE document IS NOT NULL
)
SELECT person_type, count(*) AS com_documento, count(*) FILTER (WHERE cpf_valido IS FALSE) AS cpf_com_dv_invalido
FROM d GROUP BY person_type;

ROLLBACK;
