import type { BillingReadiness } from '../../api/resources'

/**
 * Texto da orientação para regularizar a OS (BUG-001), no mesmo vocabulário da recusa do backend. Nunca aprova nada:
 * só diz o que falta e leva o operador ao orçamento.
 */
export function readinessMessage(r: BillingReadiness) {
  const pending = r.pendingItems === 1 ? '1 item aguardando' : `${r.pendingItems} itens aguardando`
  const base = {
    NO_QUOTE: 'A OS não tem orçamento. Monte o orçamento com as peças e os serviços, apresente ao cliente e registre a aprovação antes de finalizar.',
    NOT_PRESENTED: 'O orçamento da OS ainda não foi apresentado ao cliente. Apresente o orçamento e registre a aprovação antes de finalizar.',
    AWAITING_DECISION: `O orçamento foi apresentado, mas a aprovação do cliente não foi registrada (${pending} decisão). Registre a decisão pelo link do cliente ou pela decisão interna antes de finalizar.`,
    ALL_REJECTED: 'O cliente recusou todos os itens apresentados, então não há valor aprovado para cobrar. Apresente uma nova versão do orçamento ou cancele a OS.',
    READY: '', SELECTION_REQUIRED: '',
  }[r.readiness]
  return r.supersededApprovals > 0 && base
    ? `${base} Atenção: uma aprovação anterior deixou de valer porque uma versão nova do item foi apresentada depois.` : base
}

/** Derivado da própria situação: não depende de um campo calculado vir no JSON. */
export const canFinish = (r: BillingReadiness) => r.readiness === 'READY' || r.readiness === 'SELECTION_REQUIRED'
