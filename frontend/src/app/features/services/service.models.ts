/** Contrato de API del catálogo de servicios (S5). */
export type PriceType = 'FIXED' | 'FROM' | 'PER_UNIT' | 'PER_SESSION' | 'VARIABLE';

export const PRICE_TYPE_LABELS: Record<PriceType, string> = {
  FIXED: 'Precio fijo',
  FROM: 'Desde',
  PER_UNIT: 'Por unidad',
  PER_SESSION: 'Por sesión',
  VARIABLE: 'Variable',
};

export interface ServiceResponse {
  id: string;
  name: string;
  description: string | null;
  category: string | null;
  suggestedDurationMinutes: number | null;
  priceType: PriceType | null;
  /** Solo llega con `service:manage`; para el resto es null. */
  referencePrice: number | null;
  active: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface ServiceRequest {
  name: string;
  description?: string | null;
  category?: string | null;
  suggestedDurationMinutes?: number | null;
  priceType?: PriceType | null;
  referencePrice?: number | null;
}
