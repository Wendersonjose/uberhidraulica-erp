import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import { json, lastBody, mockApi, renderAt, requestsTo, session } from './harness'
import { caretAfterMask, hasInvalidTaxIdCharacters, maskTaxIdInput, maskZipCode } from '../utils/taxId'

// BUG-002/003/004: dados sintéticos; nenhum provedor real é chamado (o fetch é simulado).

const paste = async (element: HTMLElement, text: string) => { await userEvent.clear(element); await userEvent.click(element); await userEvent.paste(text) }

const address = (zipCode: string, overrides: Record<string, unknown> = {}) => ({
  zipCode, street: 'Avenida João Naves de Ávila', district: 'Santa Mônica', city: 'Uberlândia', state: 'MG',
  ibgeCode: '3170206', generic: false, provider: 'BRASILAPI', ...overrides,
})

const company = {
  cnpj: '11222333000181', legalName: 'EMPRESA SINTETICA LTDA', tradeName: 'SINTETICA', registrationStatus: 'ATIVA', openingDate: '2015-03-10',
  mainCnaeCode: '4530703', mainCnaeDescription: 'Comércio a varejo de peças', phone: '3432221111', email: 'contato@sintetica.com.br',
  addressCompletedFromZipCode: false,
  address: { zipCode: '38400000', streetType: 'RUA', street: 'RUA DAS FLORES', number: '123', complement: 'SALA 2', district: 'CENTRO',
    city: 'UBERLANDIA', state: 'MG', federalRevenueCityCode: '5403', ibgeCode: '3170206' },
}

// ------------------------------------------------------------------ máscaras

test('CPF e CNPJ recebem máscara progressiva, com ou sem pontuação, e o CNPJ alfanumérico mantém as letras', () => {
  for (const typed of ['52998224725', '529.982.247-25', '529982247-25', '529.982.24725'])
    expect(maskTaxIdInput(typed, 'CPF')).toBe('529.982.247-25')
  expect(maskTaxIdInput('529982', 'CPF')).toBe('529.982')
  for (const typed of ['11222333000181', '11.222.333/0001-81', '11222333/0001-81', '112223330001-81'])
    expect(maskTaxIdInput(typed, 'CNPJ')).toBe('11.222.333/0001-81')
  expect(maskTaxIdInput('00000000e08g12', 'CNPJ')).toBe('00.000.000/E08G-12')
  expect(maskTaxIdInput('012', 'CPF')).toBe('012')
  expect(hasInvalidTaxIdCharacters('529#982')).toBe(true)
  expect(maskTaxIdInput('529#982', 'CPF')).toBe('529#982')
})

test('o cursor fica no mesmo caractere depois de remascarar (edição no meio e backspace)', () => {
  // Digitou "9" na posição 2 de "52.998" → "529.98" e o cursor vai para depois do "9" inserido.
  expect(caretAfterMask('5292998', 3, maskTaxIdInput('5292998', 'CPF'))).toBe(3)
  // Backspace no fim de "529.982.2" deixa "529.982." → "529.982" com o cursor no fim.
  expect(caretAfterMask('529.982.', 8, maskTaxIdInput('529.982.', 'CPF'))).toBe(7)
  expect(caretAfterMask('', 0, '')).toBe(0)
})

test('CEP com ou sem hífen e iniciado por zero vira 00000-000', () => {
  expect(maskZipCode('01001000')).toBe('01001-000')
  expect(maskZipCode('38400-000')).toBe('38400-000')
  expect(maskZipCode('384')).toBe('384')
})

// ------------------------------------------------------------------ cliente: CEP

test('CEP completo busca o endereço, preenche, leva o foco ao número e permite edição depois', async () => {
  const fetch = mockApi({ 'GET /api/lookups/cep/01001000': address('01001000', { street: 'Praça da Sé', district: 'Sé', city: 'São Paulo', state: 'SP' }) })
  renderAt('/clientes/novo/pf')
  const cep = await screen.findByLabelText('CEP')
  await userEvent.type(cep, '01001000')
  expect(cep).toHaveValue('01001-000')
  await waitFor(() => expect(screen.getByLabelText('Logradouro')).toHaveValue('Praça da Sé'))
  expect(screen.getByLabelText('Bairro')).toHaveValue('Sé')
  expect(screen.getByLabelText('Cidade')).toHaveValue('São Paulo')
  expect(screen.getByLabelText('UF')).toHaveValue('SP')
  await waitFor(() => expect(screen.getByLabelText('Número')).toHaveFocus())
  expect(requestsTo(fetch, 'GET', '/api/lookups/cep/01001000')).toHaveLength(1)
  await userEvent.clear(screen.getByLabelText('Logradouro'))
  await userEvent.type(screen.getByLabelText('Logradouro'), 'Praça da Sé, lado ímpar')
  expect(screen.getByLabelText('Logradouro')).toHaveValue('Praça da Sé, lado ímpar')
})

test('CEP não sobrescreve o que o operador já digitou, nem número e complemento', async () => {
  mockApi({ 'GET /api/lookups/cep/38400000': address('38400000') })
  renderAt('/clientes/novo/pf')
  await userEvent.type(await screen.findByLabelText('Logradouro'), 'Rua digitada pelo operador')
  await userEvent.type(screen.getByLabelText('Número'), '45')
  await userEvent.type(screen.getByLabelText('Complemento'), 'Fundos')
  await userEvent.type(screen.getByLabelText('CEP'), '38400-000')
  await waitFor(() => expect(screen.getByLabelText('Cidade')).toHaveValue('Uberlândia'))
  expect(screen.getByLabelText('Logradouro')).toHaveValue('Rua digitada pelo operador')
  expect(screen.getByLabelText('Número')).toHaveValue('45')
  expect(screen.getByLabelText('Complemento')).toHaveValue('Fundos')
})

test('trocar o CEP rápido descarta a resposta atrasada do CEP anterior', async () => {
  let releaseSlow: (response: Response) => void = () => {}
  mockApi({
    'GET /api/lookups/cep/38400000': () => new Promise<Response>(resolve => { releaseSlow = resolve }),
    'GET /api/lookups/cep/01001000': address('01001000', { street: 'Praça da Sé', district: 'Sé', city: 'São Paulo', state: 'SP' }),
  })
  renderAt('/clientes/novo/pf')
  const cep = await screen.findByLabelText('CEP')
  await paste(cep, '38400000')
  await screen.findByText('Buscando endereço do CEP…')
  await paste(cep, '01001000')
  await waitFor(() => expect(screen.getByLabelText('Cidade')).toHaveValue('São Paulo'))
  await act(async () => { releaseSlow(json(address('38400000'))) })
  expect(screen.getByLabelText('Cidade')).toHaveValue('São Paulo')
  expect(screen.getByLabelText('Logradouro')).toHaveValue('Praça da Sé')
})

test('provedor fora do ar não bloqueia o cadastro manual e permite consultar de novo', async () => {
  let calls = 0
  const fetch = mockApi({
    'GET /api/lookups/cep/38400000': () => (++calls === 1
      ? json({ code: 'LOOKUP_UNAVAILABLE', message: 'Consulta de CEP indisponível no momento; preencha os dados manualmente' }, 503)
      : json(address('38400000'))),
    'POST /api/customers': { id: 'c9' }, 'GET /api/customers/c9': { id: 'c9', personType: 'PF', name: 'Cliente', status: 'ACTIVE' },
    'GET /api/customers/c9/vehicles': [], 'GET /api/work-orders': [],
  })
  renderAt('/clientes/novo/pf')
  await userEvent.type(await screen.findByLabelText('CEP'), '38400000')
  expect(await screen.findByText(/Consulta de CEP indisponível/)).toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: 'Consultar o CEP novamente' }))
  await waitFor(() => expect(screen.getByLabelText('Cidade')).toHaveValue('Uberlândia'))
  await userEvent.type(screen.getByLabelText('Nome completo *'), 'Cliente Manual')
  await userEvent.type(screen.getByLabelText('Telefone *'), '34999990000')
  await userEvent.click(screen.getByRole('button', { name: 'Salvar cliente' }))
  await waitFor(() => expect(requestsTo(fetch, 'POST', '/api/customers')).toHaveLength(1))
  expect(lastBody(fetch, 'POST', '/api/customers').address).toMatchObject({ zipCode: '38400000', city: 'Uberlândia', state: 'MG' })
})

test('CEP inexistente mostra a mensagem do servidor e o endereço continua editável', async () => {
  mockApi({ 'GET /api/lookups/cep/99999999': () => json({ code: 'LOOKUP_CEP_NOT_FOUND', message: 'CEP não encontrado; confira o número ou preencha o endereço manualmente' }, 404) })
  renderAt('/clientes/novo/pf')
  await userEvent.type(await screen.findByLabelText('CEP'), '99999-999')
  expect(await screen.findByText(/CEP não encontrado/)).toBeInTheDocument()
  await userEvent.type(screen.getByLabelText('Cidade'), 'Uberlândia')
  expect(screen.getByLabelText('Cidade')).toHaveValue('Uberlândia')
})

// ------------------------------------------------------------------ cliente: CPF e CNPJ

test('CPF colado com qualquer máscara aparece formatado e vai normalizado ao servidor; CPF não é consultado fora', async () => {
  const fetch = mockApi({ 'POST /api/customers': { id: 'c9' }, 'GET /api/customers/c9': { id: 'c9', personType: 'PF', name: 'X', status: 'ACTIVE' },
    'GET /api/customers/c9/vehicles': [], 'GET /api/work-orders': [] })
  renderAt('/clientes/novo/pf')
  const cpf = await screen.findByLabelText('CPF')
  await paste(cpf, '529982247-25')
  expect(cpf).toHaveValue('529.982.247-25')
  await userEvent.type(screen.getByLabelText('Nome completo *'), 'Cliente Sintético')
  await userEvent.type(screen.getByLabelText('Telefone *'), '34999990000')
  await userEvent.click(screen.getByRole('button', { name: 'Salvar cliente' }))
  await waitFor(() => expect(lastBody(fetch, 'POST', '/api/customers')?.document).toBe('52998224725'))
  expect(fetch.mock.calls.some(([input]) => String(input).startsWith('/api/lookups/cnpj'))).toBe(false)
})

test('CPF com dígito errado é recusado antes de enviar', async () => {
  const fetch = mockApi({})
  renderAt('/clientes/novo/pf')
  await paste(await screen.findByLabelText('CPF'), '529.982.247-26')
  await userEvent.type(screen.getByLabelText('Nome completo *'), 'Cliente')
  await userEvent.type(screen.getByLabelText('Telefone *'), '34999990000')
  await userEvent.click(screen.getByRole('button', { name: 'Salvar cliente' }))
  expect(await screen.findByText('CPF inválido: confira os dígitos')).toBeInTheDocument()
  expect(requestsTo(fetch, 'POST', '/api/customers')).toHaveLength(0)
})

test('CNPJ válido consulta a Receita uma vez e preenche razão social, contato e endereço completo', async () => {
  const fetch = mockApi({ 'GET /api/lookups/cnpj/11222333000181': company, 'GET /api/lookups/cep/38400000': address('38400000') })
  renderAt('/clientes/novo/pj')
  const cnpj = await screen.findByLabelText('CNPJ')
  await paste(cnpj, '11222333/0001-81')
  expect(cnpj).toHaveValue('11.222.333/0001-81')
  await waitFor(() => expect(screen.getByLabelText('Razão social *')).toHaveValue('EMPRESA SINTETICA LTDA'))
  expect(screen.getByLabelText('Telefone *')).toHaveValue('(34) 3222-1111')
  expect(screen.getByLabelText('E-mail')).toHaveValue('contato@sintetica.com.br')
  expect(screen.getByLabelText('CEP')).toHaveValue('38400-000')
  expect(screen.getByLabelText('Logradouro')).toHaveValue('RUA DAS FLORES')
  expect(screen.getByLabelText('Número')).toHaveValue('123')
  expect(screen.getByLabelText('Complemento')).toHaveValue('SALA 2')
  expect(screen.getByLabelText('Bairro')).toHaveValue('CENTRO')
  expect(screen.getByLabelText('Cidade')).toHaveValue('UBERLANDIA')
  expect(screen.getByLabelText('UF')).toHaveValue('MG')
  const summary = screen.getByRole('status', { name: 'Dados da Receita Federal' })
  expect(within(summary).getByText('SINTETICA')).toBeInTheDocument()
  expect(within(summary).getByText(/4530703/)).toBeInTheDocument()
  // O CEP veio da Receita: a consulta de CEP não roda por cima do que acabou de ser preenchido.
  expect(requestsTo(fetch, 'GET', '/api/lookups/cep/38400000')).toHaveLength(0)
  expect(requestsTo(fetch, 'GET', '/api/lookups/cnpj/11222333000181')).toHaveLength(1)
})

test('CNPJ alfanumérico digitado em minúsculas é aceito e consultado em maiúsculas', async () => {
  const fetch = mockApi({ 'GET /api/lookups/cnpj/00000000E08G12': () => json({ code: 'LOOKUP_CNPJ_NOT_FOUND', message: 'CNPJ não encontrado na base pública da Receita; preencha os dados manualmente' }, 404) })
  renderAt('/clientes/novo/pj')
  const cnpj = await screen.findByLabelText('CNPJ')
  await userEvent.type(cnpj, '00000000e08g12')
  expect(cnpj).toHaveValue('00.000.000/E08G-12')
  expect(await screen.findByText(/CNPJ não encontrado/)).toBeInTheDocument()
  expect(requestsTo(fetch, 'GET', '/api/lookups/cnpj/00000000E08G12')).toHaveLength(1)
})

test('CNPJ inválido não consulta e não impede preencher à mão', async () => {
  const fetch = mockApi({})
  renderAt('/clientes/novo/pj')
  await paste(await screen.findByLabelText('CNPJ'), '11.222.333/0001-82')
  await userEvent.type(screen.getByLabelText('Razão social *'), 'Empresa Manual')
  expect(fetch.mock.calls.some(([input]) => String(input).startsWith('/api/lookups/'))).toBe(false)
})

test('edição de cliente não consulta CNPJ nem CEP ao abrir a tela', async () => {
  const existing = { id: 'c5', personType: 'PJ', name: 'Empresa Já Cadastrada', document: '11222333000181', phone: '3432221111', email: null,
    address: { zipCode: '38400000', street: 'Rua Própria', number: '9', complement: null, district: 'Centro', city: 'Uberlândia', state: 'MG' },
    status: 'ACTIVE', createdAt: '2026-09-17T10:00:00Z', updatedAt: '2026-09-17T10:00:00Z' }
  const fetch = mockApi({ 'GET /api/customers/c5': existing })
  renderAt('/clientes/c5/editar')
  expect(await screen.findByLabelText('CNPJ')).toHaveValue('11.222.333/0001-81')
  expect(screen.getByLabelText('CEP')).toHaveValue('38400-000')
  expect(screen.getByLabelText('Logradouro')).toHaveValue('Rua Própria')
  expect(fetch.mock.calls.some(([input]) => String(input).startsWith('/api/lookups/'))).toBe(false)
})

// ------------------------------------------------------------------ fornecedor

test('fornecedor PJ: CNPJ preenche nome fantasia e endereço, nunca a inscrição estadual', async () => {
  const fetch = mockApi({ 'GET /api/lookups/cnpj/11222333000181': company }, { ...session, permissions: ['PURCHASE_VIEW', 'PURCHASE_SUPPLIER_MANAGE'] })
  renderAt('/compras/fornecedores/novo')
  await paste(await screen.findByLabelText('CNPJ'), '11222333000181')
  await waitFor(() => expect(screen.getByLabelText(/Razão social/)).toHaveValue('EMPRESA SINTETICA LTDA'))
  expect(screen.getByLabelText('Nome fantasia')).toHaveValue('SINTETICA')
  expect(screen.getByLabelText('Inscrição estadual')).toHaveValue('')
  expect(screen.getByLabelText('Cidade')).toHaveValue('UBERLANDIA')
  expect(screen.getByLabelText('UF')).toHaveValue('MG')
  expect(requestsTo(fetch, 'GET', '/api/lookups/cnpj/11222333000181')).toHaveLength(1)
})

// ------------------------------------------------------------------ troca de CEP e edição (itens 5 e 6 da revisão)

test('trocar o CEP substitui o endereço da consulta anterior e limpa o que o novo CEP não informa', async () => {
  mockApi({
    'GET /api/lookups/cep/01001000': address('01001000', { street: 'Praça da Sé', district: 'Sé', city: 'São Paulo', state: 'SP' }),
    'GET /api/lookups/cep/38420000': address('38420000', { street: null, district: null, city: 'Monte Alegre de Minas', state: 'MG', generic: true }),
  })
  renderAt('/clientes/novo/pf')
  const cep = await screen.findByLabelText('CEP')
  await paste(cep, '01001000')
  await waitFor(() => expect(screen.getByLabelText('Logradouro')).toHaveValue('Praça da Sé'))
  await userEvent.type(screen.getByLabelText('Número'), '10')
  await paste(cep, '38420-000')
  await waitFor(() => expect(screen.getByLabelText('Cidade')).toHaveValue('Monte Alegre de Minas'))
  expect(screen.getByLabelText('Logradouro')).toHaveValue('')
  expect(screen.getByLabelText('Bairro')).toHaveValue('')
  expect(screen.getByLabelText('UF')).toHaveValue('MG')
  expect(screen.getByLabelText('Número')).toHaveValue('10')
})

test('edição de PF: trocar o CEP substitui o endereço salvo e preserva número e complemento', async () => {
  const existing = { id: 'c6', personType: 'PF', name: 'Cliente Antigo', document: '52998224725', phone: '34999990000', email: null,
    address: { zipCode: '38400000', street: 'Rua Antiga', number: '77', complement: 'Casa 2', district: 'Bairro Antigo', city: 'Uberlândia', state: 'MG' },
    status: 'ACTIVE', createdAt: '2026-09-17T10:00:00Z', updatedAt: '2026-09-17T10:00:00Z' }
  const fetch = mockApi({ 'GET /api/customers/c6': existing,
    'GET /api/lookups/cep/01001000': address('01001000', { street: 'Praça da Sé', district: 'Sé', city: 'São Paulo', state: 'SP' }),
    'PUT /api/customers/c6': { ...existing }, 'GET /api/customers/c6/vehicles': [], 'GET /api/work-orders': [] })
  renderAt('/clientes/c6/editar')
  const cep = await screen.findByLabelText('CEP')
  expect(fetch.mock.calls.some(([input]) => String(input).startsWith('/api/lookups/'))).toBe(false)
  await paste(cep, '01001-000')
  await waitFor(() => expect(screen.getByLabelText('Logradouro')).toHaveValue('Praça da Sé'))
  expect(screen.getByLabelText('Bairro')).toHaveValue('Sé')
  expect(screen.getByLabelText('Cidade')).toHaveValue('São Paulo')
  expect(screen.getByLabelText('UF')).toHaveValue('SP')
  expect(screen.getByLabelText('Número')).toHaveValue('77')
  expect(screen.getByLabelText('Complemento')).toHaveValue('Casa 2')
  await userEvent.click(screen.getByRole('button', { name: 'Salvar cliente' }))
  await waitFor(() => expect(lastBody(fetch, 'PUT', '/api/customers/c6')?.address)
    .toEqual({ zipCode: '01001000', street: 'Praça da Sé', number: '77', complement: 'Casa 2', district: 'Sé', city: 'São Paulo', state: 'SP' }))
  expect(lastBody(fetch, 'PUT', '/api/customers/c6').document).toBe('52998224725')
})

test('edição de PJ: trocar o CNPJ consulta a Receita e só completa campos vazios do cadastro', async () => {
  const existing = { id: 'c7', personType: 'PJ', name: 'Nome Já Curado Ltda', document: '67757350000178', phone: '3432220000', email: null,
    address: null, status: 'ACTIVE', createdAt: '2026-09-17T10:00:00Z', updatedAt: '2026-09-17T10:00:00Z' }
  const fetch = mockApi({ 'GET /api/customers/c7': existing, 'GET /api/lookups/cnpj/11222333000181': company })
  renderAt('/clientes/c7/editar')
  const cnpj = await screen.findByLabelText('CNPJ')
  expect(cnpj).toHaveValue('67.757.350/0001-78')
  await paste(cnpj, '11.222.333/0001-81')
  await waitFor(() => expect(screen.getByLabelText('Cidade')).toHaveValue('UBERLANDIA'))
  expect(screen.getByLabelText('Razão social *')).toHaveValue('Nome Já Curado Ltda')
  expect(screen.getByLabelText('Telefone *')).toHaveValue('3432220000')
  expect(screen.getByLabelText('E-mail')).toHaveValue('contato@sintetica.com.br')
  expect(requestsTo(fetch, 'GET', '/api/lookups/cnpj/11222333000181')).toHaveLength(1)
})
