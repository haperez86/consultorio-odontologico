import { TestBed } from '@angular/core/testing';
import { OdontogramComponent } from './odontogram.component';
import { Dentition, ToothSelection } from './odontogram.models';
import { fakeConditions, fakeFinding, fakeOdontogram } from './testing';

describe('OdontogramComponent', () => {
  function setup(dentition: Dentition = 'ADULT', inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(OdontogramComponent);
    fixture.componentRef.setInput('dentition', dentition);
    for (const [k, v] of Object.entries(inputs)) {
      fixture.componentRef.setInput(k, v);
    }
    const emitted: ToothSelection[] = [];
    fixture.componentInstance.toothSelect.subscribe((s) => emitted.push(s));
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    return { fixture, el, emitted };
  }
  const tooth = (el: HTMLElement, code: number) => el.querySelector<SVGElement>(`[data-tooth="${code}"]`)!;

  it('dibuja 32 piezas adultas y 20 temporales en orden anatómico', () => {
    const adult = setup('ADULT');
    const codes = Array.from(adult.el.querySelectorAll('[data-tooth]')).map((e) => e.getAttribute('data-tooth'));
    expect(codes).toHaveLength(32);
    expect(codes.slice(0, 3)).toEqual(['18', '17', '16']);
    expect(codes[8]).toBe('21');
    expect(codes[16]).toBe('48');
    const temp = setup('TEMPORARY');
    expect(temp.el.querySelectorAll('[data-tooth]')).toHaveLength(20);
    expect(temp.el.querySelectorAll('[data-tooth="55"]')).toHaveLength(1);
  });

  it('cada pieza muestra su número y 5 superficies con nombre accesible', () => {
    const { el } = setup();
    const t = tooth(el, 16);
    expect(t.textContent).toContain('16');
    const surfaces = Array.from(t.querySelectorAll('[role="button"]')).map((s) => s.getAttribute('aria-label'));
    expect(surfaces).toHaveLength(5);
    expect(surfaces.some((l) => l?.includes('oclusal') && l.includes('(O)'))).toBe(true);
    expect(surfaces.some((l) => l?.includes('mesial'))).toBe(true);
  });

  it('coloca mesial hacia la línea media según el cuadrante', () => {
    const { el } = setup();
    const left = (code: number) => tooth(el, code).querySelectorAll('polygon')[1].getAttribute('aria-label');
    // slot order: top, left, center, right, bottom
    expect(left(11)).toContain('distal');
    expect(left(21)).toContain('mesial');
  });

  it('pinta el estado vigente con etiqueta corta, patrón y texto accesible', () => {
    const teeth = fakeOdontogram('ADULT', {
      16: { surfaces: { O: fakeFinding() } },
      18: { whole: fakeFinding({ id: 'f2', toothCode: 18, surface: null, conditionCode: 'AUSENTE', conditionName: 'Ausente' }) },
    }).teeth;
    const { el } = setup('ADULT', { teeth });
    const o = Array.from(tooth(el, 16).querySelectorAll('polygon')).find((p) => p.getAttribute('aria-label')?.includes('(O)'))!;
    expect(o.getAttribute('aria-label')).toContain('Caries');
    expect(o.getAttribute('style')).toContain('danger-hatch');
    expect(tooth(el, 16).textContent).toContain('CA');
    expect(tooth(el, 16).getAttribute('aria-label')).toContain('oclusal / incisal: Caries');
    expect(tooth(el, 18).textContent).toContain('AU');
    expect(tooth(el, 18).classList.contains('tooth--absent')).toBe(true);
    expect(tooth(el, 17).getAttribute('aria-label')).toBe('Pieza 17, sin registro');
  });

  it('distingue una pieza sin registro de un «Sin hallazgos» registrado (D-M06-02)', () => {
    const sano = { conditionCode: 'SANO', conditionName: 'Sin hallazgos' };
    const teeth = fakeOdontogram('ADULT', {
      14: { whole: fakeFinding({ ...sano, toothCode: 14, surface: null }) },
      15: { surfaces: { O: fakeFinding({ ...sano, toothCode: 15 }) } },
      16: { surfaces: { O: fakeFinding() } },
      26: {
        whole: fakeFinding({ toothCode: 26, surface: null, conditionCode: 'AUSENTE', conditionName: 'Ausente' }),
        surfaces: { O: fakeFinding({ ...sano, toothCode: 26 }), M: fakeFinding({ toothCode: 26, surface: 'M' }) },
      },
    }).teeth;
    const { el } = setup('ADULT', { teeth });
    const aria = (code: number) => tooth(el, code).getAttribute('aria-label');
    const surface = (code: number, s: string) =>
      Array.from(tooth(el, code).querySelectorAll('polygon')).find((p) => p.getAttribute('aria-label')!.includes(`(${s})`))!;

    expect(aria(17)).toBe('Pieza 17, sin registro');
    expect(surface(17, 'O').getAttribute('aria-label')).toBe('Pieza 17, superficie oclusal / incisal (O): sin registro');
    expect(tooth(el, 17).querySelectorAll('text')).toHaveLength(1); // only the tooth number

    expect(aria(14)).toBe('Pieza 14, pieza completa: Sin hallazgos');
    expect(tooth(el, 14).textContent).toContain('OK');
    expect(aria(15)).toBe('Pieza 15, oclusal / incisal: Sin hallazgos');
    expect(surface(15, 'O').getAttribute('aria-label')).toBe('Pieza 15, superficie oclusal / incisal (O): Sin hallazgos');
    expect(tooth(el, 15).textContent).toContain('OK');
    expect(surface(15, 'M').getAttribute('aria-label')).toContain('sin registro');

    expect(aria(16)).toBe('Pieza 16, oclusal / incisal: Caries');
    expect(aria(26)).toBe('Pieza 26, pieza completa: Ausente, mesial: Caries, oclusal / incisal: Sin hallazgos');
  });

  it('selecciona superficie y pieza completa por clic', () => {
    const { el, fixture, emitted } = setup();
    const surf = Array.from(tooth(el, 26).querySelectorAll<SVGElement>('polygon')).find((p) => p.getAttribute('aria-label')?.includes('(V)'))!;
    surf.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    tooth(el, 26).querySelector<SVGElement>('.tooth__hit')!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    fixture.detectChanges();
    expect(emitted).toEqual([
      { code: 26, surface: 'V' },
      { code: 26, surface: null },
    ]);
  });

  it('refleja la selección: pieza resaltada y superficie con aria-pressed', () => {
    const { el } = setup('ADULT', { selected: { code: 16, surface: 'O' } });
    expect(tooth(el, 16).classList.contains('tooth--sel')).toBe(true);
    const pressed = tooth(el, 16).querySelectorAll('polygon[aria-pressed="true"]');
    expect(pressed).toHaveLength(1);
    expect(pressed[0].getAttribute('aria-label')).toContain('(O)');
  });

  it('teclado: flechas mueven el foco, Enter elige la pieza y M/D/V/L/O la superficie', () => {
    const { el, fixture, emitted } = setup();
    expect(tooth(el, 18).getAttribute('tabindex')).toBe('0');
    expect(tooth(el, 17).getAttribute('tabindex')).toBe('-1');
    tooth(el, 18).dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(tooth(el, 17).getAttribute('tabindex')).toBe('0');
    expect(tooth(el, 18).getAttribute('tabindex')).toBe('-1');
    tooth(el, 17).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    tooth(el, 17).dispatchEvent(new KeyboardEvent('keydown', { key: 'o', bubbles: true }));
    tooth(el, 17).dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();
    expect(emitted).toEqual([
      { code: 17, surface: null },
      { code: 17, surface: 'O' },
    ]);
    expect(tooth(el, 47).getAttribute('tabindex')).toBe('0');
  });

  it('Enter sobre una superficie la elige sin elegir la pieza completa', () => {
    const { el, emitted } = setup();
    const surf = tooth(el, 11).querySelectorAll<SVGElement>('polygon')[2];
    surf.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    expect(emitted).toEqual([{ code: 11, surface: 'O' }]);
  });

  it('muestra la leyenda con etiqueta y avisa si la lista no está validada', () => {
    const { el, fixture } = setup('ADULT', { conditions: fakeConditions(false) });
    const legend = el.querySelector('.odo__legend')!;
    expect(legend.textContent).toContain('Caries');
    expect(legend.textContent).toContain('CA');
    expect(el.textContent).toContain('pendiente de validación por el odontólogo');
    fixture.componentRef.setInput('conditions', fakeConditions(true));
    fixture.detectChanges();
    expect(el.textContent).not.toContain('pendiente de validación');
  });
});
