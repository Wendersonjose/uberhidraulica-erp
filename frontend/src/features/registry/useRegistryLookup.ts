import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { ApiError } from '../../api/http'
import { lookupsApi, type AddressLookup, type CompanyLookup } from '../../api/lookups'
import { isValidCnpj, normalizeTaxId, zipCodeDigits } from '../../utils/taxId'

export type LookupState = { status: 'idle' | 'loading' | 'done' | 'error'; message: string }
const IDLE: LookupState = { status: 'idle', message: '' }

const failure = (error: unknown, fallback: string) =>
  error instanceof ApiError && error.status !== 500 ? error.message : fallback

/**
 * Consulta automática quando o valor fica completo (CEP com 8 dígitos, CNPJ válido), sem repetir a mesma consulta.
 *
 * - Respostas fora de ordem são descartadas: só vale a resposta da última consulta disparada (sequência + abort).
 * - `retry` consulta de novo o valor atual, mesmo que já tenha sido consultado.
 * - `skip(value)` marca um valor como já resolvido — usado quando o CNPJ já trouxe o CEP e o endereço, para a
 *   consulta de CEP não sobrescrever o que acabou de ser preenchido.
 * - Falha nunca bloqueia o formulário: vira só uma mensagem, e o operador continua digitando à mão.
 */
function useAutoLookup<T>(key: string | null, fetcher: (key: string, signal: AbortSignal) => Promise<T>,
                          onResult: (result: T) => void, messages: { loading: string; failed: string }) {
  const [current, setState] = useState<LookupState & { key: string | null }>({ ...IDLE, key: null })
  const lastKey = useRef<string | null>(null)
  const sequence = useRef(0)
  const controller = useRef<AbortController | null>(null)
  const resultHandler = useRef(onResult)
  useEffect(() => { resultHandler.current = onResult })

  const run = useCallback((value: string) => {
    controller.current?.abort()
    const abort = new AbortController()
    controller.current = abort
    const id = ++sequence.current
    lastKey.current = value
    setState({ status: 'loading', message: messages.loading, key: value })
    fetcher(value, abort.signal).then(result => {
      if (id !== sequence.current) return
      resultHandler.current(result)
      setState({ status: 'done', message: '', key: value })
    }, error => {
      if (id !== sequence.current || abort.signal.aborted) return
      setState({ status: 'error', message: failure(error, messages.failed), key: value })
    })
  }, [fetcher, messages.loading, messages.failed])

  useEffect(() => {
    if (key === null) {
      // Valor incompleto: cancela a consulta anterior e esquece o último consultado, para permitir repetir.
      controller.current?.abort()
      sequence.current++
      lastKey.current = null
      return
    }
    if (key === lastKey.current) return
    run(key)
  }, [key, run])

  useEffect(() => () => controller.current?.abort(), [])

  // Estado de uma consulta anterior (outro valor) não aparece: o campo mudou, a mensagem antiga não vale mais.
  const state: LookupState = current.key !== null && current.key === key ? { status: current.status, message: current.message } : IDLE
  return {
    state,
    retry: () => { if (key) run(key) },
    skip: (value: string) => { lastKey.current = value },
  }
}

const cepMessages = { loading: 'Buscando endereço do CEP…', failed: 'Não foi possível consultar o CEP agora; preencha o endereço manualmente.' }
const cnpjMessages = { loading: 'Consultando CNPJ na Receita…', failed: 'Não foi possível consultar o CNPJ agora; preencha os dados manualmente.' }
const fetchCep = (zip: string, signal: AbortSignal) => lookupsApi.cep(zip, signal)
const fetchCnpj = (cnpj: string, signal: AbortSignal) => lookupsApi.cnpj(cnpj, signal)

export function useZipCodeLookup(zipCode: string, onResult: (address: AddressLookup) => void) {
  const raw = zipCode ?? ''
  const digits = raw.replace(/\D/g, '')
  const complete = digits.length === 8 && raw.replace(/[\d\s.-]/g, '') === '' && digits !== '00000000' ? zipCodeDigits(digits) : null
  return useAutoLookup(complete, fetchCep, onResult, cepMessages)
}

export function useCnpjLookup(document: string, enabled: boolean, onResult: (company: CompanyLookup) => void) {
  const normalized = normalizeTaxId(document)
  return useAutoLookup(enabled && isValidCnpj(normalized) ? normalized : null, fetchCnpj, onResult, cnpjMessages)
}

/**
 * Política de preenchimento:
 * - um campo recebe o valor consultado se estiver vazio ou se ainda tiver o valor que uma consulta anterior pôs;
 * - um campo que a consulta anterior preencheu e a nova consulta não informa é limpo (não fica dado de outro CEP/CNPJ);
 * - o que o operador digitou nunca é sobrescrito nem limpo;
 * - `adopt` é chamado quando o operador troca um CEP que estava completo: o endereço atual (inclusive o que veio do cadastro, na edição)
 *   passa a ser substituível pela nova consulta — número e complemento não entram, porque o CEP não os informa.
 */
export function useAutofillGuard<K extends string>() {
  const filled = useRef<Partial<Record<K, string>>>({})
  const fill = useCallback((current: Record<K, string>, incoming: Partial<Record<K, string | null | undefined>>) => {
    const patch: Partial<Record<K, string>> = {}
    for (const key of Object.keys(incoming) as K[]) {
      const value = (incoming[key] ?? '').trim()
      const now = (current[key] ?? '').trim()
      const replaceable = now === '' || (filled.current[key] !== undefined && now === filled.current[key])
      if (!replaceable || value === now) { if (value && value === now) filled.current[key] = value; continue }
      patch[key] = value
      if (value) filled.current[key] = value
      else delete filled.current[key]
    }
    return patch
  }, [])
  const adopt = useCallback((current: Record<K, string>, keys: K[]) => {
    for (const key of keys) {
      const now = (current[key] ?? '').trim()
      if (now) filled.current[key] = now
    }
  }, [])
  return useMemo(() => ({ fill, adopt }), [fill, adopt])
}
