-- =====================================================================================================
-- Diagnóstico da OS #4 (BUG-001) — SOMENTE LEITURA. Supabase › SQL Editor (produção).
-- Toda a execução fica numa transação READ ONLY: qualquer escrita falha. Termina em ROLLBACK.
-- Não seleciona documento do cliente, IP, user agent, tokens nem hashes.
-- Regra do código (QuoteBillingService): um item só entra na cobrança se a sua versão CORRENTE — a de maior
-- revision_sequence entre as que foram APRESENTADAS — tem decisão APPROVE em workshop.quote_decision.
-- =====================================================================================================
BEGIN TRANSACTION READ ONLY;

-- 1. A OS e a etapa atual
SELECT wo.id, wo.number, s.name AS status, s.stage, wo.opened_at AT TIME ZONE 'America/Sao_Paulo' AS aberta,
       wo.execution_started_at AT TIME ZONE 'America/Sao_Paulo' AS execucao, wo.finished_at
FROM workorder.work_order wo JOIN workorder.status s ON s.id = wo.status_id
WHERE wo.number = 4;

-- 2. Histórico de status: como a OS chegou em execução (manual x automático)
SELECT h.changed_at AT TIME ZONE 'America/Sao_Paulo' AS quando, f.name AS de, t.name AS para, t.stage, h.automatic, h.reason
FROM workorder.work_order_status_history h
JOIN workorder.work_order wo ON wo.id = h.work_order_id
LEFT JOIN workorder.status f ON f.id = h.from_status_id
JOIN workorder.status t ON t.id = h.to_status_id
WHERE wo.number = 4
ORDER BY h.changed_at;

-- 3. Orçamentos e apresentações (revisões) da OS
SELECT q.id AS quote_id, q.created_at AT TIME ZONE 'America/Sao_Paulo' AS orcamento_criado,
       r.revision_number, r.status AS revisao_status, r.presented_at AT TIME ZONE 'America/Sao_Paulo' AS apresentada,
       r.valid_until AT TIME ZONE 'America/Sao_Paulo' AS valida_ate
FROM workshop.quote q
JOIN workorder.work_order wo ON wo.id = q.work_order_id
LEFT JOIN workshop.quote_revision r ON r.quote_id = q.id
WHERE wo.number = 4
ORDER BY q.created_at, r.revision_number;

-- 4. Itens: versão corrente apresentada e decisão (o mesmo critério do faturamento)
WITH os AS (SELECT id FROM workorder.work_order WHERE number = 4),
versions AS (
    SELECT qi.quote_id, qi.id AS item_id, iv.id AS item_revision_id, iv.revision_sequence, iv.description,
           iv.quantity, iv.unit_price, iv.discount_amount, iv.total_price,
           EXISTS (SELECT 1 FROM workshop.quote_revision_item ri
                   JOIN workshop.quote_revision r ON r.id = ri.quote_revision_id
                   WHERE ri.quote_item_revision_id = iv.id AND r.presented_at IS NOT NULL) AS apresentada,
           d.decision_type
    FROM workshop.quote q
    JOIN os ON os.id = q.work_order_id
    JOIN workshop.quote_item qi ON qi.quote_id = q.id
    JOIN workshop.quote_item_revision iv ON iv.quote_item_id = qi.id
    LEFT JOIN workshop.quote_decision d ON d.quote_item_revision_id = iv.id
)
SELECT v.*,
       v.revision_sequence = max(v.revision_sequence) FILTER (WHERE v.apresentada) OVER (PARTITION BY v.item_id) AS e_versao_corrente
FROM versions v
ORDER BY v.quote_id, v.item_id, v.revision_sequence;

-- 5. Decisões registradas (canal e instante; sem dados pessoais)
SELECT s.quote_id, s.quote_revision_id, s.channel, s.contact_channel, s.occurred_at AT TIME ZONE 'America/Sao_Paulo' AS quando,
       count(d.*) AS itens_decididos, count(*) FILTER (WHERE d.decision_type = 'APPROVE') AS aprovados
FROM workshop.quote_decision_submission s
JOIN workshop.quote q ON q.id = s.quote_id
JOIN workorder.work_order wo ON wo.id = q.work_order_id
LEFT JOIN workshop.quote_decision d ON d.submission_id = s.id
WHERE wo.number = 4
GROUP BY s.id ORDER BY s.occurred_at;

-- 6. Já existe recebível? (não deveria, a OS não foi finalizada)
SELECT r.id, r.work_order_number, r.original_amount, r.created_at, r.cancelled_at
FROM finance.receivable r JOIN workorder.work_order wo ON wo.id = r.work_order_id
WHERE wo.number = 4;

-- 7. Varredura: outras OS em execução sem nenhum item aprovado na versão corrente (mesmo problema)
WITH cur AS (
    SELECT q.work_order_id, qi.id AS item_id, iv.id AS iv_id, iv.revision_sequence,
           max(iv.revision_sequence) OVER (PARTITION BY qi.id) AS max_presented
    FROM workshop.quote q
    JOIN workshop.quote_item qi ON qi.quote_id = q.id
    JOIN workshop.quote_item_revision iv ON iv.quote_item_id = qi.id
    WHERE EXISTS (SELECT 1 FROM workshop.quote_revision_item ri JOIN workshop.quote_revision r ON r.id = ri.quote_revision_id
                  WHERE ri.quote_item_revision_id = iv.id AND r.presented_at IS NOT NULL)
)
SELECT wo.number, s.name AS status
FROM workorder.work_order wo JOIN workorder.status s ON s.id = wo.status_id
WHERE s.stage = 'EM_EXECUCAO'
  AND NOT EXISTS (SELECT 1 FROM cur JOIN workshop.quote_decision d ON d.quote_item_revision_id = cur.iv_id
                  WHERE cur.work_order_id = wo.id AND cur.revision_sequence = cur.max_presented AND d.decision_type = 'APPROVE')
ORDER BY wo.number;

ROLLBACK;
