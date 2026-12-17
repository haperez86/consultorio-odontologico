import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ImportReviewView } from '../document.models';
import { ImportReviewPanelComponent } from './import-review-panel.component';

const VIEW: ImportReviewView = {
  review: {
    fields: [
      { key: 'patient_name', label: 'Nombre', type: 'TEXT', recognized: true },
      { key: 'antecedente_especial', label: 'Antecedente especial', type: 'TEXT', recognized: false },
    ],
    signers: [
      { role: 'DENTIST', label: 'ODONTÓLOGO TRATANTE', optionalMention: false, source: 'HEADING', confident: true, alternative: null },
      { role: 'PATIENT', label: 'PACIENTE O REPRESENTANTE LEGAL', optionalMention: false, source: 'HEADING', confident: false, alternative: 'LEGAL_REPRESENTATIVE' },
      { role: 'WITNESS', label: 'TESTIGO (OPCIONAL)', optionalMention: true, source: 'HEADING', confident: true, alternative: null },
    ],
    selections: [{ key: 'autoriza', label: 'Autorización', kind: 'AUTHORIZATION', options: ['Autorizo', 'No autorizo'] }],
    dates: [{ label: 'Fecha', format: 'SEGMENTED_BLANK', fieldKey: 'document_date' }],
    signatureBoxes: [{ caption: 'Firma', role: 'PATIENT', widthPt: 120, freeHeightPt: 10, status: 'OCCUPIED', reason: 'El texto impreso ocupa el recuadro.' }],
    notes: [
      { code: 'SENTENCE', text: 'Comprendo que debo' },
      { code: 'AMBIGUOUS_COLUMNS', text: 'TESTIGO (OPCIONAL)' },
      { code: 'DRAWN_SHAPES', text: '1' },
    ],
  },
  pdfSignatures: [
    { spec: null, status: 'COMPATIBLE', widthPt: 106, heightPt: 55, reason: 'Libre.', occupiedBy: [] },
    { spec: null, status: 'MANUAL_REVIEW', widthPt: null, heightPt: null, reason: 'No se encontró el rótulo.', occupiedBy: [] },
  ],
  pdfMeasured: true,
};

@Component({
  imports: [ImportReviewPanelComponent],
  template: `<app-import-review-panel [view]="view()" [declaredKeys]="keys()" [discardedKeys]="gone()" [canDiscard]="canDiscard()" (discard)="discarded = $event" />`,
})
class Host {
  view = signal(VIEW);
  keys = signal(['patient_name', 'antecedente_especial']);
  gone = signal<string[]>([]);
  canDiscard = signal(true);
  discarded = '';
}

describe('ImportReviewPanelComponent', () => {
  function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    return { fixture, host: fixture.componentInstance, el: fixture.nativeElement as HTMLElement };
  }

  it('diferencia con texto reconocido, pendiente, descartado, compatible, insuficiente y revisión manual', () => {
    const { el } = setup();
    const text = el.textContent ?? '';
    for (const label of ['Reconocido', 'Pendiente de revisión', 'Descartado', 'Compatible', 'Ocupada por texto', 'Revisión manual']) {
      expect(text).toContain(label);
    }
    // Cada estado lleva icono y texto: nunca solo color.
    el.querySelectorAll('sn-status-badge').forEach((b) => {
      expect(b.querySelector('sn-icon')).not.toBeNull();
      expect(b.textContent?.trim().length).toBeGreaterThan(0);
    });
  });

  it('cuenta lo que necesita revisión y lo agrupa arriba', () => {
    const { el } = setup();
    // 1 campo pendiente + 1 firmante dudoso + 2 notas manuales + 1 caja ocupada + 1 área PDF por revisar
    expect(el.querySelector('.review__count')?.textContent).toContain('6 elementos necesitan tu revisión');
    expect(el.querySelector('h3')?.textContent).toContain('Requieren revisión manual');
  });

  it('muestra firmantes sin imponer obligatoriedad y marca la ambigüedad paciente/representante', () => {
    const { el } = setup();
    const text = el.textContent ?? '';
    expect(text).toContain('Confirmar el rol');
    expect(text).toContain('también podría ser Representante legal');
    expect(text).toContain('el documento lo marca como opcional');
    expect(text).toContain('La obligatoriedad la decide el odontólogo responsable');
    expect(text).not.toMatch(/obligatori[oa]\s*:\s*sí/i);
  });

  it('el motivo de cada área está en español y nombra lo que la ocupa', () => {
    const { el } = setup();
    expect(el.textContent).toContain('Libre y con al menos el mínimo legible.');
    expect(el.textContent).toContain('No se pudo medir con fiabilidad; no se inventa un tamaño.');
    expect(el.textContent).toContain('Hay texto impreso dentro del espacio: no se declara compatible.');
    expect(el.textContent).not.toContain('No se encontró el rótulo.');
    expect(el.textContent).not.toMatch(/\.\./);
  });

  it('las opciones se muestran sin ninguna marcada', () => {
    const { el } = setup();
    expect(el.textContent).toContain('Autorizo / No autorizo');
    expect(el.textContent).toContain('Ninguna viene marcada');
    expect(el.querySelectorAll('input[checked]').length).toBe(0);
  });

  it('descartar solo se ofrece para campos pendientes y con permiso de edición', () => {
    const { el, host, fixture } = setup();
    const buttons = el.querySelectorAll<HTMLButtonElement>('button');
    expect(buttons.length).toBe(1);
    expect(buttons[0].getAttribute('aria-label')).toBe('Descartar campo Antecedente especial');
    buttons[0].click();
    expect(host.discarded).toBe('antecedente_especial');
    host.canDiscard.set(false);
    fixture.detectChanges();
    expect(el.querySelectorAll('button').length).toBe(0);
  });

  it('un campo que la persona quitó figura como descartado; uno que el borrador nunca tuvo no se presenta como descartado', () => {
    const { el, host, fixture } = setup();
    host.keys.set(['patient_name']);
    fixture.detectChanges();
    const row = () => Array.from(el.querySelectorAll('li')).find((li) => li.textContent?.includes('antecedente_especial'))!;
    expect(row().textContent).toContain('No está en el borrador');
    expect(row().textContent).not.toContain('Descartado');
    expect(el.querySelectorAll('button').length).toBe(0);
    host.gone.set(['antecedente_especial']);
    fixture.detectChanges();
    expect(row().textContent).toContain('Descartado');
    expect(row().textContent).not.toContain('No está en el borrador');
  });

  it('sin mapa adjunto aclara que la medida del PDF no existe y no inventa tamaños', () => {
    const { el, host, fixture } = setup();
    host.view.set({ ...VIEW, pdfSignatures: [], pdfMeasured: false });
    fixture.detectChanges();
    expect(el.textContent).toContain('aún no existe');
    expect(el.textContent).not.toMatch(/\b(empty|legible minimum|could not)\b/);
  });
});
