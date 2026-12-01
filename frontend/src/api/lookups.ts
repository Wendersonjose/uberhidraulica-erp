import { api } from './http'
import { normalizeTaxId, zipCodeDigits } from '../utils/taxId'

/** Endereço de um CEP (BrasilAPI, com ViaCEP de reserva, sempre pelo backend). */
export type AddressLookup = {
  zipCode: string; street: string | null; district: string | null; city: string; state: string
  ibgeCode: string | null; generic: boolean; provider: string
}

/** Dados públicos de um CNPJ (BrasilAPI pelo backend). Inscrição estadual não existe nesta fonte. */
export type CompanyLookup = {
  cnpj: string; legalName: string | null; tradeName: string | null; registrationStatus: string | null; openingDate: string | null
  mainCnaeCode: string | null; mainCnaeDescription: string | null; phone: string | null; email: string | null
  addressCompletedFromZipCode: boolean
  address: {
    zipCode: string | null; streetType: string | null; street: string | null; number: string | null; complement: string | null
    district: string | null; city: string | null; state: string | null; federalRevenueCityCode: string | null; ibgeCode: string | null
  }
}

/** O navegador nunca chama o provedor direto: a CSP de produção só permite a própria origem. */
export const lookupsApi = {
  cnpj: (cnpj: string, signal?: AbortSignal) => api<CompanyLookup>(`/api/lookups/cnpj/${encodeURIComponent(normalizeTaxId(cnpj))}`, { signal }),
  cep: (zipCode: string, signal?: AbortSignal) => api<AddressLookup>(`/api/lookups/cep/${zipCodeDigits(zipCode)}`, { signal }),
}
