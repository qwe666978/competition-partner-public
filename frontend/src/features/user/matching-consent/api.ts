import { http } from '../../../api/http'

export const consentFields = ['SKILLS', 'COMMON_TIME', 'GOALS', 'PREFERENCES'] as const
export type ConsentField = (typeof consentFields)[number]
export interface MatchingConsent {
  version: number
  useFields: ConsentField[]
  displayFields: ConsentField[]
}
export interface ConsentUpdate {
  expectedVersion: number
  useFields: ConsentField[]
  displayFields: ConsentField[]
}

// Fail closed if a response cannot be represented exactly by the browser.
function readConsent(value: MatchingConsent): MatchingConsent {
  const validFields = (fields: unknown): fields is ConsentField[] =>
    Array.isArray(fields) &&
    fields.every((field) => consentFields.includes(field)) &&
    new Set(fields).size === fields.length
  if (
    !value ||
    !Number.isSafeInteger(value.version) ||
    value.version < 0 ||
    !validFields(value.useFields) ||
    !validFields(value.displayFields) ||
    !value.displayFields.every((field) => value.useFields.includes(field))
  )
    throw new Error('Invalid consent response')
  return {
    version: value.version,
    useFields: [...value.useFields],
    displayFields: [...value.displayFields],
  }
}

export const matchingConsentApi = {
  async read(): Promise<MatchingConsent> {
    return readConsent(
      (await http.get<{ data: MatchingConsent }>('/me/matching-consent')).data.data,
    )
  },
  async save(body: ConsentUpdate): Promise<MatchingConsent> {
    return readConsent(
      (await http.put<{ data: MatchingConsent }>('/me/matching-consent', body)).data.data,
    )
  },
}
