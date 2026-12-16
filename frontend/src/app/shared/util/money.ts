/**
 * Dinero del módulo financiero (S5): el contrato lo envía y recibe como cadena decimal
 * (`"700000"`, `"1250.50"`). Aquí nunca se usan `float`/`double` para decidir nada: las
 * comparaciones de validación se hacen con enteros BigInt en centavos y el servidor calcula los saldos.
 */

const DECIMAL = /^\d{1,15}(\.\d{1,2})?$/;

/** Normaliza lo que el usuario escribe (`1.250,50`, `1250,5`, `$ 700.000`) a una cadena decimal con punto o `null` si no es válida. */
export function normalizeMoneyInput(raw: string | null | undefined): string | null {
  if (raw === null || raw === undefined) {
    return null;
  }
  let text = raw.replace(/[\s$]/g, '');
  if (text === '') {
    return null;
  }
  const hasComma = text.includes(',');
  const hasDot = text.includes('.');
  if (hasComma && hasDot) {
    // El último separador es el decimal; el otro es de miles.
    const decimalIsComma = text.lastIndexOf(',') > text.lastIndexOf('.');
    text = decimalIsComma ? text.replace(/\./g, '').replace(',', '.') : text.replace(/,/g, '');
  } else if (hasComma) {
    text = /^\d{1,3}(,\d{3})+$/.test(text) ? text.replace(/,/g, '') : text.replace(',', '.');
  } else if (hasDot && /^\d{1,3}(\.\d{3})+$/.test(text)) {
    text = text.replace(/\./g, '');
  }
  return DECIMAL.test(text) ? text : null;
}

/** Cadena decimal válida (hasta 2 decimales) -> centavos enteros. `null` si no es válida. */
export function toCents(value: string | null | undefined): bigint | null {
  const normalized = normalizeMoneyInput(value);
  if (normalized === null) {
    return null;
  }
  const [whole, frac = ''] = normalized.split('.');
  return BigInt(whole) * 100n + BigInt(frac.padEnd(2, '0'));
}

/** Centavos -> cadena decimal para el API (`"700000"`, `"1250.50"`). */
export function centsToString(cents: bigint): string {
  const negative = cents < 0n;
  const abs = negative ? -cents : cents;
  const whole = abs / 100n;
  const frac = abs % 100n;
  const text = frac === 0n ? `${whole}` : `${whole}.${frac.toString().padStart(2, '0')}`;
  return negative ? `-${text}` : text;
}

/** Cadena lista para enviar al API a partir de lo escrito, o `null` si no es un valor válido. */
export function toApiAmount(raw: string | null | undefined): string | null {
  const cents = toCents(raw);
  return cents === null ? null : centsToString(cents);
}

/** `true` si la entrada es un monto válido y mayor que cero. */
export function isPositiveAmount(raw: string | null | undefined): boolean {
  const cents = toCents(raw);
  return cents !== null && cents > 0n;
}

/** Suma exacta en centavos de cadenas decimales (las inválidas cuentan 0). */
export function sumCents(values: ReadonlyArray<string | null | undefined>): bigint {
  return values.reduce<bigint>((acc, v) => acc + (toCents(v) ?? 0n), 0n);
}

/** Compara dos montos decimales: negativo, 0 o positivo. Inválidos cuentan 0. */
export function compareMoney(a: string | null | undefined, b: string | null | undefined): number {
  const x = toCents(a) ?? 0n;
  const y = toCents(b) ?? 0n;
  return x < y ? -1 : x > y ? 1 : 0;
}

/**
 * Formatea una cadena decimal del API como COP (es-CO). Muestra los decimales que trae el valor:
 * `"700000"` -> `$ 700.000`, `"1250.50"` -> `$ 1.250,50`.
 */
export function formatMoney(value: string | null | undefined): string {
  if (value === null || value === undefined || value === '') {
    return '—';
  }
  // Los resultados (neto, resultado de caja) pueden ser negativos; la entrada de usuario sigue rechazando negativos en toCents.
  const negative = value.trim().startsWith('-');
  const magnitude = toCents(negative ? value.trim().slice(1) : value);
  if (magnitude === null) {
    return value;
  }
  const cents = negative && magnitude !== 0n ? -magnitude : magnitude;
  const abs = magnitude;
  const hasFraction = abs % 100n !== 0n;
  const formatter = new Intl.NumberFormat('es-CO', {
    style: 'currency',
    currency: 'COP',
    minimumFractionDigits: hasFraction ? 2 : 0,
    maximumFractionDigits: hasFraction ? 2 : 0,
  });
  // Se formatea la cadena decimal exacta (sin pasar por float) cuando el motor lo soporta.
  return formatter.format(centsToString(cents) as unknown as number);
}
