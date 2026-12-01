import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import { json, mockApi, renderAt, requestsTo, session } from './harness'

// BUG-001 e BUG-005: OS em execução sem aprovação comercial. Dados sintéticos.

const as = (permissions: string[]) => ({ ...session, permissions })
const lifecycle = { executionStartedAt: '2026-11-20T10:00:00Z', finishedAt: null, finishedBy: null, deliveredAt: null, deliveredBy: null,
  cancelledAt: null, cancelledBy: null, cancellationReason: null }
const execution = { id: 's6', name: 'Em execução', stage: 'EM_EXECUCAO', position: 60, active: true, stageDefault: true }
const opened = { id: 's1', name: 'Aberta', stage: 'ABERTA', position: 10, active: true, stageDefault: true }
const order = (status = 'EM_EXECUCAO', statusInfo = execution) => ({ id: 'o4', number: 4, customerId: 'c1', vehicleId: 'v1', entryMileage: null,
  openedAt: '2026-11-18T10:00:00Z', status, statusInfo, complaint: 'Vazamento', notes: null, lifecycle, services: [], products: [] })
const readiness = (value: string, extra: Record<string, unknown> = {}) => ({ readiness: value, quotes: 1, approvedItems: 0, pendingItems: 0,
  rejectedItems: 0, draftItems: 0, supersededApprovals: 0, approvedTotal: null, ...extra })
const base = {
  'GET /api/customers/c1': { id: 'c1', name: 'Cliente Sintético' },
  'GET /api/vehicles/v1': { id: 'v1', manufacturer: 'Volvo', model: 'FH', plate: 'TST4A44' },
  'GET /api/services': [], 'GET /api/products': [], 'GET /api/work-orders/o4/status-history': [],
  'GET /api/work-order-statuses': [{ status: execution, orderCount: 1 }, { status: opened, orderCount: 0 }],
  'GET /api/work-orders/o4/purchases': [],
}

test('OS em execução com orçamento aguardando decisão mostra UMA orientação com atalho e esconde o finalizar', async () => {
  mockApi({ ...base, 'GET /api/work-orders/o4': order(),
    'GET /api/work-orders/o4/quotes/billing-readiness': readiness('AWAITING_DECISION', { pendingItems: 2 }) }, as(['FINANCE_BILL']))
  renderAt('/ordens-servico/o4')
  const guidance = await screen.findByRole('alert', { name: 'Regularização comercial pendente' })
  expect(guidance).toHaveTextContent('2 itens aguardando decisão')
  expect(within(guidance).getByRole('link', { name: 'Regularizar orçamento' })).toHaveAttribute('href', '/ordens-servico/o4/orcamentos')
  expect(screen.getAllByRole('alert')).toHaveLength(1)
  expect(screen.queryByRole('button', { name: 'Finalizar OS' })).not.toBeInTheDocument()
})

test('OS sem orçamento orienta a montar o orçamento', async () => {
  mockApi({ ...base, 'GET /api/work-orders/o4': order(), 'GET /api/work-orders/o4/quotes/billing-readiness': readiness('NO_QUOTE', { quotes: 0 }) },
    as(['FINANCE_BILL']))
  renderAt('/ordens-servico/o4')
  expect(await screen.findByRole('link', { name: 'Montar orçamento' })).toBeInTheDocument()
  expect(screen.getByRole('alert')).toHaveTextContent('A OS não tem orçamento')
})

test('orçamento todo recusado e aprovação substituída aparecem explicados', async () => {
  mockApi({ ...base, 'GET /api/work-orders/o4': order(),
    'GET /api/work-orders/o4/quotes/billing-readiness': readiness('ALL_REJECTED', { rejectedItems: 1, supersededApprovals: 1 }) }, as(['FINANCE_BILL']))
  renderAt('/ordens-servico/o4')
  const guidance = await screen.findByRole('alert')
  expect(guidance).toHaveTextContent('recusou todos os itens')
  expect(guidance).toHaveTextContent('aprovação anterior deixou de valer')
})

test('recusa por falta de aprovação no clique fecha a confirmação e mostra a mensagem uma única vez', async () => {
  let checks = 0
  const fetch = mockApi({ ...base, 'GET /api/work-orders/o4': order(),
    // Pronta na abertura; a aprovação foi desfeita antes do clique, e o servidor recusa.
    'GET /api/work-orders/o4/quotes/billing-readiness': () => json(++checks === 1 ? readiness('READY', { approvedItems: 1, approvedTotal: 100 })
      : readiness('AWAITING_DECISION', { pendingItems: 1 })),
    'POST /api/work-orders/o4/finish': () => json({ code: 'WORK_ORDER_WITHOUT_BILLING_BASIS', message: 'O orçamento foi apresentado, mas a aprovação do cliente não foi registrada (1 item aguardando decisão).' }, 409),
  }, as(['FINANCE_BILL']))
  renderAt('/ordens-servico/o4')
  await userEvent.click(await screen.findByRole('button', { name: 'Finalizar OS' }))
  const dialog = screen.getByRole('group', { name: /Finalizar a OS/ })
  await userEvent.click(within(dialog).getByRole('button', { name: 'Finalizar OS' }))
  await screen.findByRole('alert', { name: 'Regularização comercial pendente' })
  expect(screen.getAllByText(/aprovação do cliente não foi registrada/)).toHaveLength(1)
  expect(screen.queryByRole('group', { name: /Finalizar a OS/ })).not.toBeInTheDocument()
  expect(requestsTo(fetch, 'POST', '/api/work-orders/o4/finish')).toHaveLength(1)
})

test('OS aprovada finaliza normalmente', async () => {
  const fetch = mockApi({ ...base, 'GET /api/work-orders/o4': order(),
    'GET /api/work-orders/o4/quotes/billing-readiness': readiness('READY', { approvedItems: 2, approvedTotal: 350 }),
    'POST /api/work-orders/o4/finish': { id: 'o4' } }, as(['FINANCE_BILL']))
  renderAt('/ordens-servico/o4')
  await userEvent.click(await screen.findByRole('button', { name: 'Finalizar OS' }))
  await userEvent.click(within(screen.getByRole('group', { name: /Finalizar a OS/ })).getByRole('button', { name: 'Finalizar OS' }))
  await waitFor(() => expect(requestsTo(fetch, 'POST', '/api/work-orders/o4/finish')).toHaveLength(1))
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

test('clique repetido em "Iniciar execução" envia um único pedido e o erro aparece uma vez', async () => {
  let release: (response: Response) => void = () => {}
  const fetch = mockApi({ ...base, 'GET /api/work-orders/o4': order('ABERTA', opened),
    'POST /api/work-orders/o4/start-execution': () => new Promise<Response>(resolve => { release = resolve }) }, as([]))
  renderAt('/ordens-servico/o4')
  const start = await screen.findByRole('button', { name: 'Iniciar execução' })
  await userEvent.click(start)
  await userEvent.click(screen.getByRole('button', { name: 'Processando…' }))
  release(json({ code: 'INVALID_TRANSITION', message: 'Transição não permitida' }, 409))
  expect(await screen.findByText('Transição não permitida')).toBeInTheDocument()
  expect(screen.getAllByRole('alert')).toHaveLength(1)
  expect(requestsTo(fetch, 'POST', '/api/work-orders/o4/start-execution')).toHaveLength(1)
})
