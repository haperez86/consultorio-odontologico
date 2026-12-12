/**
 * Textos legales de la firma remota en UN solo lugar.
 * PENDIENTE: la redacción exacta debe ser aprobada por el consultorio / asesoría legal antes de producción.
 * Los códigos (`code`) viajan al backend en `acceptedStatements` y no deben cambiar.
 */
export const SIGNING_STATEMENTS = {
  readComplete: { code: 'READ_COMPLETE', text: 'Declaro que leí el documento completo.' },
  expressAcceptance: { code: 'EXPRESS_ACCEPTANCE', text: 'Acepto expresamente firmar este documento.' },
} as const;

export const PAGE_TITLE = 'Firma de documento · Salud & Estética Dental';
export const UNAVAILABLE_TEXT = 'Este enlace ya no está disponible. Pide uno nuevo al consultorio.';
export const REJECT_REASON_MAX = 300;
