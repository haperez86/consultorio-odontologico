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
  /** Módulo financiero (F1): tarifa vigente validada; ausente o null si no hay (llega con `finance:read`). */
  currentPrice?: CurrentPrice | null;
  /** Tarifas propuestas a la espera de validación. */
  pendingPrices?: number;
  parentServiceId?: string | null;
  categoryCode?: string | null;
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

/** Tarifa vigente = última validada con vigencia iniciada. El dinero viaja como cadena decimal. */
export interface CurrentPrice {
  amount: string;
  priceType: PriceType;
  validFrom: string;
}

export type TariffStatus = 'PENDIENTE_VALIDACION' | 'VALIDADA' | 'RECHAZADA';

/** Fila del historial inmutable de tarifas de un servicio (RF-086). */
export interface ServicePrice {
  id: string;
  priceType: PriceType;
  amount: string;
  status: TariffStatus;
  validFrom: string;
  reason: string | null;
  proposedByName?: string | null;
  proposedAt?: string | null;
  decidedByName?: string | null;
  decidedAt?: string | null;
  decisionReason?: string | null;
}

export interface ProposePriceRequest {
  priceType: PriceType;
  amount: string;
  validFrom: string;
  reason: string;
}
