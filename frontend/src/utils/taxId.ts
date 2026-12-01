/**
 * CPF e CNPJ (inclusive o CNPJ alfanumérico da IN RFB 2.229/2024 / NT Conjunta 2025.001) no navegador.
 *
 * Só dá retorno rápido ao usuário: quem decide é sempre o backend (`TaxIds`), que repete a mesma validação.
 * Normalizar remove apenas os separadores de máscara (`.` `/` `-`) e espaços — letras nunca são removidas, porque
 * fazem parte do CNPJ alfanumérico; qualquer outro caractere torna o documento inválido.
 */
const CNPJ_WEIGHTS_1 = [5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2]
const CNPJ_WEIGHTS_2 = [6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2]
const SEPARATORS = /[./\s-]/g

/** Sem máscara e em maiúsculas. Caracteres que não são separador continuam no texto, para a validação recusar. */
export const normalizeTaxId = (value: string | null | undefined) => (value ?? '').replace(SEPARATORS, '').toUpperCase()

/** Há algo além de algarismos, letras e separadores de máscara. */
export const hasInvalidTaxIdCharacters = (value: string) => /[^0-9A-Z]/.test(normalizeTaxId(value))

function cnpjDigit(cnpj: string, length: number, weights: number[]) {
  let sum = 0
  for (let i = 0; i < length; i++) sum += (cnpj.charCodeAt(i) - 48) * weights[i]
  const remainder = sum % 11
  return remainder < 2 ? 0 : 11 - remainder
}

export function isValidCnpj(value: string) {
  const cnpj = normalizeTaxId(value)
  if (!/^[0-9A-Z]{12}[0-9]{2}$/.test(cnpj) || new Set(cnpj).size === 1) return false
  return cnpj.charCodeAt(12) - 48 === cnpjDigit(cnpj, 12, CNPJ_WEIGHTS_1) && cnpj.charCodeAt(13) - 48 === cnpjDigit(cnpj, 13, CNPJ_WEIGHTS_2)
}

function cpfDigit(cpf: string, length: number) {
  let sum = 0
  for (let i = 0; i < length; i++) sum += Number(cpf[i]) * (length + 1 - i)
  const remainder = (sum * 10) % 11
  return remainder === 10 ? 0 : remainder
}

export function isValidCpf(value: string) {
  const cpf = normalizeTaxId(value)
  if (!/^[0-9]{11}$/.test(cpf) || new Set(cpf).size === 1) return false
  return Number(cpf[9]) === cpfDigit(cpf, 9) && Number(cpf[10]) === cpfDigit(cpf, 10)
}

/** Máscara de CPF (11) ou CNPJ (14, numérico ou alfanumérico); qualquer outro texto volta como veio (ex.: CPF mascarado). */
export function formatTaxId(value: string | null | undefined) {
  if (!value) return '—'
  if (/^[0-9]{11}$/.test(value)) return value.replace(/(\d{3})(\d{3})(\d{3})(\d{2})/, '$1.$2.$3-$4')
  if (/^[0-9A-Z]{12}[0-9]{2}$/.test(value)) return value.replace(/^(.{2})(.{3})(.{3})(.{4})(.{2})$/, '$1.$2.$3/$4-$5')
  return value
}

export type TaxIdKind = 'CPF' | 'CNPJ'

/**
 * Máscara progressiva enquanto o operador digita ou cola: `529.982.2`, `11.222.333/0001-8`, `00.000.000/E08G-12`.
 * CPF aceita só algarismos (no máximo 11); CNPJ aceita letras nas 12 primeiras posições (no máximo 14). O que não
 * cabe na máscara é preservado sem formatação, para a validação apontar o erro em vez de esconder o caractere.
 */
export function maskTaxIdInput(value: string, kind: TaxIdKind) {
  const raw = normalizeTaxId(value)
  if (hasInvalidTaxIdCharacters(value)) return value
  if (kind === 'CPF') {
    if (/[A-Z]/.test(raw) || raw.length > 11) return raw
    return groups(raw, [3, 3, 3, 2], ['.', '.', '-'])
  }
  if (raw.length > 14) return raw
  return groups(raw, [2, 3, 3, 4, 2], ['.', '.', '/', '-'])
}

function groups(raw: string, sizes: number[], separators: string[]) {
  let out = '', index = 0
  for (let i = 0; i < sizes.length && index < raw.length; i++) {
    if (i > 0) out += separators[i - 1]
    out += raw.slice(index, index + sizes[i])
    index += sizes[i]
  }
  return out
}

/**
 * Onde o cursor deve ficar depois de remascarar: na mesma posição relativa aos caracteres significativos (letras e
 * algarismos), não à string com máscara — assim backspace e edição no meio não "pulam" o cursor para o fim.
 */
export function caretAfterMask(previous: string, caret: number, masked: string) {
  const significantBefore = normalizeTaxId(previous.slice(0, caret)).length
  if (significantBefore === 0) return 0
  let seen = 0
  for (let i = 0; i < masked.length; i++) {
    if (/[0-9A-Za-z]/.test(masked[i])) seen++
    if (seen === significantBefore) return i + 1
  }
  return masked.length
}

/** CEP: só algarismos, até 8, com hífen depois do quinto. */
export const zipCodeDigits = (value: string | null | undefined) => (value ?? '').replace(/\D/g, '').slice(0, 8)
export function maskZipCode(value: string) {
  const digits = zipCodeDigits(value)
  return digits.length > 5 ? `${digits.slice(0, 5)}-${digits.slice(5)}` : digits
}
