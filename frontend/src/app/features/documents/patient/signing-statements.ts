/**
 * Declaraciones que acompañan a la firma. La redacción definitiva es una decisión pendiente del consultorio y de su
 * revisión jurídica: este es el único lugar donde se cambia. El backend solo recibe sus códigos (READ_COMPLETE, EXPRESS_ACCEPTANCE).
 */
export const SIGNING_STATEMENTS = {
  readComplete: 'Declaro que leí el documento completo.',
  expressAcceptance: 'Acepto expresamente firmar este documento.',
} as const;
