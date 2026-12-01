package br.com.uberhidraulica.erp.quote.application;

import br.com.uberhidraulica.erp.quote.QuoteBillingQuery;
import br.com.uberhidraulica.erp.quote.domain.DecisionType;
import br.com.uberhidraulica.erp.quote.domain.Quote;
import br.com.uberhidraulica.erp.quote.domain.QuoteItem;
import br.com.uberhidraulica.erp.quote.domain.QuoteItemRevision;
import br.com.uberhidraulica.erp.quote.port.PublicQuoteRepositoryPort;
import br.com.uberhidraulica.erp.quote.port.QuoteRepositoryPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Base comercial efetiva de faturamento, derivada das apresentações e decisões já gravadas. */
@Service
class QuoteBillingService implements QuoteBillingQuery {
    private final QuoteRepositoryPort quotes;
    private final PublicQuoteRepositoryPort decisions;

    QuoteBillingService(QuoteRepositoryPort quotes, PublicQuoteRepositoryPort decisions) {
        this.quotes = quotes;
        this.decisions = decisions;
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public BillingBasis billingBasisForFinalization(UUID workOrderId, UUID billingQuoteId) {
        // Bloqueio primeiro; leitura depois. Nenhum dado de orçamento desta OS foi carregado antes nesta transação.
        quotes.lockByWorkOrderId(workOrderId);
        List<BillingCandidate> candidates = derive(workOrderId);
        List<UUID> ids = candidates.stream().map(BillingCandidate::quoteId).toList();
        if (billingQuoteId != null)
            return candidates.stream().filter(candidate -> candidate.quoteId().equals(billingQuoteId)).findFirst()
                    .map(candidate -> new BillingBasis(Outcome.SELECTED, candidate, ids))
                    .orElse(new BillingBasis(Outcome.NOT_ELIGIBLE, null, ids));
        if (candidates.isEmpty()) return new BillingBasis(Outcome.NO_BASIS, null, ids);
        if (candidates.size() > 1) return new BillingBasis(Outcome.SELECTION_REQUIRED, null, ids);
        return new BillingBasis(Outcome.SELECTED, candidates.get(0), ids);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BillingCandidate> billingCandidates(UUID workOrderId) { return derive(workOrderId); }

    @Override
    @Transactional(readOnly = true)
    public BillingReadiness billingReadiness(UUID workOrderId) {
        List<Quote> all = quotes.findByWorkOrderId(workOrderId);
        int approved = 0, pending = 0, rejected = 0, draft = 0, superseded = 0;
        for (Quote quote : all) {
            Map<UUID, DecisionType> decided = decisions.decisionsByQuote(quote.id());
            for (QuoteItem item : quote.items()) {
                Optional<QuoteItemRevision> current = item.revisions().stream()
                        .filter(revision -> quote.presentedSomewhere(revision.id()))
                        .max(Comparator.comparingInt(QuoteItemRevision::revisionSequence));
                if (current.isEmpty()) { draft++; continue; }
                DecisionType decision = decided.get(current.get().id());
                if (decision == DecisionType.APPROVE) approved++;
                else if (decision == DecisionType.REJECT) rejected++;
                else pending++;
                if (decision != DecisionType.APPROVE && item.revisions().stream()
                        .anyMatch(revision -> !revision.id().equals(current.get().id()) && decided.get(revision.id()) == DecisionType.APPROVE))
                    superseded++;
            }
        }
        List<BillingCandidate> candidates = derive(workOrderId);
        Readiness readiness;
        if (candidates.size() == 1) readiness = Readiness.READY;
        else if (candidates.size() > 1) readiness = Readiness.SELECTION_REQUIRED;
        else if (all.isEmpty()) readiness = Readiness.NO_QUOTE;
        else if (pending > 0) readiness = Readiness.AWAITING_DECISION;
        else if (rejected > 0) readiness = Readiness.ALL_REJECTED;
        else readiness = Readiness.NOT_PRESENTED;
        return new BillingReadiness(readiness, all.size(), approved, pending, rejected, draft, superseded,
                candidates.size() == 1 ? candidates.get(0).approvedTotal() : null);
    }

    private List<BillingCandidate> derive(UUID workOrderId) {
        List<BillingCandidate> candidates = new ArrayList<>();
        for (Quote quote : quotes.findByWorkOrderId(workOrderId)) {
            Map<UUID, DecisionType> decided = decisions.decisionsByQuote(quote.id());
            List<BillingLine> lines = quote.items().stream()
                    .map(item -> approvedCurrentRevision(quote, item, decided).map(revision -> line(item, revision)))
                    .flatMap(Optional::stream)
                    .toList();
            if (lines.isEmpty()) continue;
            BigDecimal total = lines.stream().map(BillingLine::totalPrice).reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(QuoteItemRevision.CHARGED_SCALE, QuoteItemRevision.CHARGED_ROUNDING);
            candidates.add(new BillingCandidate(quote.id(), quote.workOrderId(), total, lines));
        }
        return candidates;
    }

    /**
     * Versão corrente = a de maior sequência entre as efetivamente apresentadas, isto é, a não substituída.
     * Só conta quando é ela, e não uma anterior, que tem decisão {@code APPROVE}.
     */
    private static Optional<QuoteItemRevision> approvedCurrentRevision(Quote quote, QuoteItem item, Map<UUID, DecisionType> decided) {
        return item.revisions().stream()
                .filter(revision -> quote.presentedSomewhere(revision.id()))
                .max(Comparator.comparingInt(QuoteItemRevision::revisionSequence))
                .filter(current -> decided.get(current.id()) == DecisionType.APPROVE);
    }

    private static BillingLine line(QuoteItem item, QuoteItemRevision revision) {
        return new BillingLine(item.id(), revision.id(), revision.description(), revision.quantity(), revision.unitPrice(),
                revision.discountAmount(), revision.totalPrice(), item.workOrderServiceId(), item.workOrderProductId());
    }
}
