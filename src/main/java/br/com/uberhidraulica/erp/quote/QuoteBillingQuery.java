package br.com.uberhidraulica.erp.quote;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Contrato público da base comercial de faturamento de uma OS (DR-0015, F-02).
 *
 * <p>Entrega apenas o que o cliente efetivamente aprovou: por item comercial, a versão corrente — a
 * apresentada e não substituída — com decisão {@code APPROVE}. Versão rejeitada, sem decisão ou substituída
 * não entra, mesmo que uma versão anterior do mesmo item tenha sido aprovada (domínio aprovado, §§56–58).
 * Nenhum total bruto de OS é usado aqui.</p>
 */
public interface QuoteBillingQuery {

    /**
     * Orçamentos da OS com ao menos um item aprovado na versão corrente; lista vazia quando não há base.
     * Consulta informativa, para a interface: não é autoridade para gerar recebível.
     */
    List<BillingCandidate> billingCandidates(UUID workOrderId);

    /**
     * Base comercial autoritativa para o recebível, dentro da transação da finalização (exige transação ativa).
     *
     * <p>Bloqueia com {@code SELECT ... FOR UPDATE} todos os orçamentos da OS, só então relê apresentações e
     * decisões, deriva de novo versões correntes e aprovações e refaz a seleção. O bloqueio dura até o commit
     * que grava o recebível: apresentação ou decisão concorrente espera, e ao continuar já não pode tornar
     * obsoleta a versão que o recebível cobrou.</p>
     *
     * @param billingQuoteId escolha do usuário, ou nulo para a seleção automática
     */
    BillingBasis billingBasisForFinalization(UUID workOrderId, UUID billingQuoteId);

    /**
     * Diagnóstico informativo de "por que esta OS pode ou não ser finalizada", pelo mesmo critério da base de
     * faturamento (BUG-001). Só leitura; não é autoridade: a finalização refaz a seleção com bloqueio.
     */
    BillingReadiness billingReadiness(UUID workOrderId);

    enum Outcome { SELECTED, NO_BASIS, SELECTION_REQUIRED, NOT_ELIGIBLE }

    /**
     * Situação comercial para finalizar.
     * <ul>
     *   <li>{@code READY}: um orçamento com item aprovado — a finalização cobra esse orçamento;</li>
     *   <li>{@code SELECTION_REQUIRED}: mais de um orçamento com item aprovado — é preciso escolher;</li>
     *   <li>{@code NO_QUOTE}: a OS não tem orçamento;</li>
     *   <li>{@code NOT_PRESENTED}: há orçamento, mas nenhuma versão foi apresentada ao cliente;</li>
     *   <li>{@code AWAITING_DECISION}: há item apresentado sem decisão do cliente (pelo link ou registro interno);</li>
     *   <li>{@code ALL_REJECTED}: todos os itens apresentados foram recusados.</li>
     * </ul>
     */
    enum Readiness { READY, SELECTION_REQUIRED, NO_QUOTE, NOT_PRESENTED, AWAITING_DECISION, ALL_REJECTED }

    /**
     * Contagem por item comercial, considerando a versão corrente (a apresentada e não substituída).
     *
     * @param draftItems          itens que nunca tiveram versão apresentada
     * @param supersededApprovals itens com aprovação numa versão anterior que deixou de valer porque uma versão nova
     *                            foi apresentada depois
     * @param approvedTotal       total aprovado do orçamento que seria cobrado; nulo quando não há um único candidato
     */
    record BillingReadiness(Readiness readiness, int quotes, int approvedItems, int pendingItems, int rejectedItems, int draftItems,
                            int supersededApprovals, BigDecimal approvedTotal) {
        /** Exposto no JSON: métodos de record não são serializados sem a anotação. */
        @com.fasterxml.jackson.annotation.JsonProperty("canFinish")
        public boolean canFinish() { return readiness == Readiness.READY || readiness == Readiness.SELECTION_REQUIRED; }
    }

    /** Resultado da seleção; {@code selected} só existe quando {@code outcome == SELECTED}. */
    record BillingBasis(Outcome outcome, BillingCandidate selected, List<UUID> candidateQuoteIds) {
        public BillingBasis {
            candidateQuoteIds = List.copyOf(candidateQuoteIds);
        }
    }

    /**
     * @param approvedTotal soma dos totais já arredondados das linhas aprovadas (DR-0007)
     */
    record BillingCandidate(UUID quoteId, UUID workOrderId, BigDecimal approvedTotal, List<BillingLine> lines) {
        public BillingCandidate {
            lines = List.copyOf(lines);
        }
    }

    record BillingLine(UUID quoteItemId, UUID quoteItemRevisionId, String description, BigDecimal quantity,
                       BigDecimal unitPrice, BigDecimal discountAmount, BigDecimal totalPrice,
                       UUID workOrderServiceId, UUID workOrderProductId) {}
}
