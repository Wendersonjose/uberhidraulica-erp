import { useLayoutEffect, useRef, type InputHTMLAttributes } from 'react'
import { caretAfterMask, maskTaxIdInput, maskZipCode, type TaxIdKind } from '../../utils/taxId'
import type { CompanyLookup } from '../../api/lookups'
import type { LookupState } from './useRegistryLookup'
import { formatCivilDate } from '../../utils/format'

type MaskedProps = Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange'> & {
  value: string; onValueChange: (value: string) => void; mask: (value: string) => string
}

/**
 * Campo com máscara aplicada a cada alteração (digitação, colagem, backspace, edição no meio) sem perder a posição
 * do cursor: ela é recalculada pelos caracteres significativos que estavam antes dele.
 */
export function MaskedInput({ value, onValueChange, mask, ...rest }: MaskedProps) {
  const ref = useRef<HTMLInputElement>(null)
  const caret = useRef<number | null>(null)
  useLayoutEffect(() => {
    const input = ref.current
    if (caret.current === null || !input || document.activeElement !== input) return
    input.setSelectionRange(caret.current, caret.current)
    caret.current = null
  })
  return <input ref={ref} className="input" value={value} {...rest} onChange={event => {
    const raw = event.target.value
    const position = event.target.selectionStart ?? raw.length
    const masked = mask(raw)
    caret.current = caretAfterMask(raw, position, masked)
    onValueChange(masked)
  }} />
}

export const DocumentInput = ({ kind, ...props }: Omit<MaskedProps, 'mask'> & { kind: TaxIdKind }) =>
  <MaskedInput inputMode={kind === 'CPF' ? 'numeric' : 'text'} autoComplete="off" spellCheck={false}
               placeholder={kind === 'CPF' ? '000.000.000-00' : '00.000.000/0000-00'} {...props} mask={value => maskTaxIdInput(value, kind)} />

export const ZipCodeInput = (props: Omit<MaskedProps, 'mask'>) =>
  <MaskedInput inputMode="numeric" autoComplete="postal-code" placeholder="00000-000" maxLength={9} {...props} mask={maskZipCode} />

/** Situação da consulta ao lado do campo: carregando, falha (com nova tentativa) — nunca bloqueia o cadastro. */
export function LookupStatus({ state, onRetry, label }: { state: LookupState; onRetry: () => void; label: string }) {
  if (state.status === 'loading') return <span className="lookup-status" role="status" aria-live="polite"><span className="spinner" aria-hidden="true" />{state.message}</span>
  if (state.status === 'error') return <span className="lookup-status warning" role="status" aria-live="polite">
    {state.message} <button type="button" className="link-button" onClick={onRetry}>Consultar {label} novamente</button>
  </span>
  return null
}

/** Dados da Receita que o cadastro de cliente não guarda, mostrados para conferência. */
export function CompanySummary({ company }: { company: CompanyLookup }) {
  const inactive = company.registrationStatus && company.registrationStatus.toUpperCase() !== 'ATIVA'
  return <div className={`notice ${inactive ? 'warning' : 'info'} full`} role="status" aria-label="Dados da Receita Federal">
    <strong>Dados da Receita Federal</strong>
    <dl className="lookup-summary">
      {company.tradeName && <div><dt>Nome fantasia</dt><dd>{company.tradeName}</dd></div>}
      {company.registrationStatus && <div><dt>Situação cadastral</dt><dd>{company.registrationStatus}</dd></div>}
      {company.openingDate && <div><dt>Abertura</dt><dd>{formatCivilDate(company.openingDate)}</dd></div>}
      {company.mainCnaeCode && <div><dt>CNAE principal</dt><dd>{company.mainCnaeCode}{company.mainCnaeDescription ? ` — ${company.mainCnaeDescription}` : ''}</dd></div>}
    </dl>
    {inactive && <p>Atenção: a situação cadastral não é ATIVA.</p>}
    {company.addressCompletedFromZipCode && <p className="muted">Parte do endereço veio do CEP, porque a Receita não informou tudo.</p>}
  </div>
}
