import {
  centsToString,
  compareMoney,
  formatMoney,
  isPositiveAmount,
  normalizeMoneyInput,
  sumCents,
  toApiAmount,
  toCents,
} from './money';

const plain = (s: string) => s.replace(/ /g, ' ');

describe('money', () => {
  it('formatea COP mostrando solo los decimales presentes', () => {
    expect(plain(formatMoney('700000'))).toBe('$ 700.000');
    expect(plain(formatMoney('1250.50'))).toBe('$ 1.250,50');
    expect(formatMoney(null)).toBe('—');
  });

  it('formatea importes negativos (neto o resultado de caja) con signo y moneda', () => {
    expect(plain(formatMoney('-25000'))).toBe('-$ 25.000');
    expect(plain(formatMoney('-1250.50'))).toBe('-$ 1.250,50');
  });

  it('no pierde precisión con importes grandes', () => {
    expect(plain(formatMoney('900719925474099.99'))).toContain('900.719.925.474.099,99');
  });

  it('normaliza las entradas habituales y rechaza las inválidas', () => {
    expect(normalizeMoneyInput('1.250,50')).toBe('1250.50');
    expect(normalizeMoneyInput('1,250.50')).toBe('1250.50');
    expect(normalizeMoneyInput('$ 700.000')).toBe('700000');
    expect(normalizeMoneyInput('1250,5')).toBe('1250.5');
    expect(normalizeMoneyInput('12.345')).toBe('12345');
    expect(normalizeMoneyInput('1.234')).toBe('1234');
    expect(normalizeMoneyInput('1.2345')).toBeNull();
    expect(normalizeMoneyInput('abc')).toBeNull();
    expect(normalizeMoneyInput('')).toBeNull();
    expect(normalizeMoneyInput('-5')).toBeNull();
  });

  it('convierte a centavos y de vuelta sin floats', () => {
    expect(toCents('0.1')).toBe(10n);
    expect(toCents('1250.50')).toBe(125050n);
    expect(centsToString(125050n)).toBe('1250.50');
    expect(centsToString(70000000n)).toBe('700000');
    expect(toApiAmount('1.250,5')).toBe('1250.50');
  });

  it('suma y compara de forma exacta (0.1 + 0.2 = 0.3)', () => {
    expect(sumCents(['0.1', '0.2'])).toBe(30n);
    expect(compareMoney('0.30', '0.3')).toBe(0);
    expect(compareMoney('100', '100.01')).toBe(-1);
    expect(compareMoney('101', '100.99')).toBe(1);
  });

  it('valida montos positivos', () => {
    expect(isPositiveAmount('1')).toBe(true);
    expect(isPositiveAmount('0')).toBe(false);
    expect(isPositiveAmount('x')).toBe(false);
  });
});
