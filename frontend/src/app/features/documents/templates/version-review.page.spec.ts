import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { FidelityInfo, VersionDetail } from '../document.models';
import { VersionReviewPage } from './version-review.page';

const URL = '/api/document-templates/t1/versions/v1';

function fidelity(o: Partial<FidelityInfo> = {}): FidelityInfo {
  return {
    state: 'NONE', fieldmapSha256: null, basePdfSha256: null, basePdfSize: null, originalSha256: null, converter: null,
    attachedAt: null, attachedByName: null, frozen: false, fields: 0, signatures: 0, selections: 0, ...o,
  };
}

const PERSISTED = fidelity({
  state: 'PERSISTED', fieldmapSha256: 'c'.repeat(64), basePdfSha256: 'd'.repeat(64), basePdfSize: 1234, originalSha256: 'e'.repeat(64),
  converter: 'LibreOffice 24.2', attachedAt: '2026-03-02T10:00:00Z', attachedByName: 'Ana Gestora', fields: 12, signatures: 2, selections: 5,
});

function detail(o: { status?: string; intact?: boolean; approvedAt?: string | null; signers?: VersionDetail['signers']; fidelity?: FidelityInfo } = {}): VersionDetail {
  return {
    templateId: 't1',
    templateCode: 'CONS-001',
    templateName: 'Plantilla de prueba',
    version: {
      id: 'v1',
      versionNo: 2,
      status: o.status ?? 'DRAFT',
      originalSha256: 'a'.repeat(64),
      contentSha256: 'b'.repeat(64),
      uploadedAt: '2026-03-01T10:00:00Z',
      approvedAt: o.approvedAt ?? null,
      approvedByName: null,
      validFrom: null,
      validUntil: null,
    },
    contentIntact: o.intact ?? true,
    hasSessionControls: false,
    fields: [
      { key: 'campo_a', label: 'Campo A', type: 'TEXT', required: true, source: 'PATIENT', options: null, anchor: null, position: 1 },
      { key: 'campo_b', label: 'Campo B', type: 'SINGLE_CHOICE', required: false, source: 'MANUAL', options: ['Uno', 'Dos'], anchor: 'x', position: 2 },
    ],
    signers: o.signers ?? [],
    suggestedSigners: [
      { role: 'PATIENT', caption: 'Firma del paciente', places: 1 },
      { role: 'WITNESS', caption: 'Testigo', places: 1 },
    ],
    fidelity: o.fidelity ?? fidelity(),
  };
}

describe('VersionReviewPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[], d: VersionDetail = detail()) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 't1', versionId: 'v1' }) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(VersionReviewPage);
    fixture.detectChanges();
    http.expectOne(URL).flush(d);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const button = (text: string) =>
      Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim().startsWith(text));
    return { fixture, el, button };
  }

  afterEach(() => http.verify());

  it('muestra estado, integridad, huellas cortas y enlace de descarga simple', () => {
    const { el } = setup(['template:manage']);
    expect(el.textContent).toContain('Borrador');
    expect(el.textContent).toContain('Íntegro');
    const code = el.querySelector('code')!;
    expect(code.textContent?.trim()).toBe('a'.repeat(12));
    expect(code.getAttribute('title')).toBe('a'.repeat(64));
    const link = el.querySelector<HTMLAnchorElement>('a[download]')!;
    expect(link.getAttribute('href')).toBe(`${URL}/original`);
    expect(el.querySelectorAll('h1').length).toBe(1);
    expect(el.textContent).not.toContain('Sonrisa');
  });

  it('avisa cuando el contenido no es íntegro y no deja aprobar', () => {
    const { el, fixture, button } = setup(['template:manage', 'template:approve'], detail({ status: 'IN_REVIEW', intact: false }));
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('No apruebes esta versión');
    button('Aprobar')!.click();
    fixture.detectChanges();
    const box = el.querySelector<HTMLInputElement>('#confirm-signers')!;
    box.checked = true;
    box.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    const approve = Array.from(el.querySelectorAll<HTMLButtonElement>('[role="dialog"] button')).find((b) => b.textContent?.trim() === 'Aprobar')!;
    expect(approve.disabled).toBe(true);
  });

  it('en borrador con manage los editores están habilitados', () => {
    const { el } = setup(['template:manage']);
    expect(el.querySelector<HTMLInputElement>('#f-label-0')!.disabled).toBe(false);
    expect(el.querySelector<HTMLSelectElement>('#s-dec-0')!.disabled).toBe(false);
    expect(Array.from(el.querySelectorAll('button')).some((b) => b.textContent?.includes('Guardar campos'))).toBe(true);
  });

  it('fuera de borrador los editores están deshabilitados y no hay guardar', () => {
    const { el } = setup(['template:manage', 'template:approve'], detail({ status: 'IN_REVIEW' }));
    expect(el.querySelector<HTMLInputElement>('#f-label-0')!.disabled).toBe(true);
    expect(el.querySelector<HTMLSelectElement>('#s-dec-0')!.disabled).toBe(true);
    expect(el.textContent).not.toContain('Guardar campos');
    expect(el.textContent).not.toContain('Guardar firmantes');
    expect(el.textContent).toContain('Solo se pueden editar campos y firmantes mientras la versión está en borrador');
  });

  it('sin manage no puede editar ni descargar el original', () => {
    const { el } = setup(['document:read']);
    expect(el.querySelector<HTMLInputElement>('#f-label-0')!.disabled).toBe(true);
    expect(el.querySelector('a[download]')).toBeNull();
    expect(el.textContent).not.toContain('Enviar a revisión');
  });

  it('nunca preselecciona la obligatoriedad de los firmantes sugeridos, testigo incluido', () => {
    const { el } = setup(['template:manage']);
    expect(el.querySelector<HTMLSelectElement>('#s-dec-0')!.value).toBe('');
    expect(el.querySelector<HTMLSelectElement>('#s-dec-1')!.value).toBe('');
    expect(el.textContent).toContain('Faltan 2 roles por decidir');
  });

  it('respeta lo ya guardado y no mezcla roles', () => {
    const { el } = setup(['template:manage'], detail({ signers: [{ role: 'PATIENT', required: true, position: 1 }, { role: 'WITNESS', required: false, position: 2 }] }));
    expect(el.querySelector<HTMLSelectElement>('#s-dec-0')!.value).toBe('required');
    expect(el.querySelector<HTMLSelectElement>('#s-dec-1')!.value).toBe('optional');
  });

  it('guarda solo los firmantes decididos', () => {
    const { el, fixture, button } = setup(['template:manage']);
    const s = el.querySelector<HTMLSelectElement>('#s-dec-0')!;
    s.value = 'required';
    s.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    button('Guardar firmantes')!.click();
    const req = http.expectOne(`${URL}/signers`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ signers: [{ role: 'PATIENT', required: true }] });
    req.flush(detail({ signers: [{ role: 'PATIENT', required: true, position: 1 }] }));
    fixture.detectChanges();
    expect(el.querySelector('[role="status"]')?.textContent).toContain('Firmantes guardados.');
  });

  it('permite agregar y quitar firmantes cuando el importador no detecta lugares de firma', () => {
    const { el, fixture, button } = setup(['template:manage'], { ...detail(), suggestedSigners: [] });
    const pick = (role: string) => {
      const select = el.querySelector<HTMLSelectElement>('#s-add')!;
      select.value = role;
      select.dispatchEvent(new Event('change'));
      fixture.detectChanges();
      button('Agregar firmante')!.click();
      fixture.detectChanges();
    };

    pick('PATIENT');
    pick('WITNESS');
    button('Quitar Testigo')!.click();
    fixture.detectChanges();
    const decision = el.querySelector<HTMLSelectElement>('#s-dec-0')!;
    expect(decision.value).toBe('');
    decision.value = 'required';
    decision.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    button('Guardar firmantes')!.click();

    const req = http.expectOne(`${URL}/signers`);
    expect(req.request.body).toEqual({ signers: [{ role: 'PATIENT', required: true }] });
    req.flush(detail({ signers: [{ role: 'PATIENT', required: true, position: 1 }] }));
  });

  it('no deja enviar a revisión una versión sin firmantes', () => {
    const { button } = setup(['template:manage'], { ...detail(), suggestedSigners: [] });
    expect(button('Enviar a revisión')!.disabled).toBe(true);
  });

  it('guarda campos editados con opciones y conserva anchor y clave', () => {
    const { el, fixture, button } = setup(['template:manage']);
    const label = el.querySelector<HTMLInputElement>('#f-label-0')!;
    label.value = 'Etiqueta nueva';
    label.dispatchEvent(new Event('input'));
    const req0 = el.querySelector<HTMLInputElement>('#f-req-0')!;
    req0.checked = false;
    req0.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    button('Guardar campos')!.click();
    const req = http.expectOne(`${URL}/fields`);
    const fields = (req.request.body as { fields: Record<string, unknown>[] }).fields;
    expect(fields[0]).toMatchObject({ key: 'campo_a', label: 'Etiqueta nueva', required: false, options: null });
    expect(fields[1]).toMatchObject({ key: 'campo_b', type: 'SINGLE_CHOICE', options: ['Uno', 'Dos'], anchor: 'x' });
    req.flush(detail());
  });

  it('no guarda campos con etiqueta vacía u opciones insuficientes', () => {
    const { el, fixture, button } = setup(['template:manage']);
    const label = el.querySelector<HTMLInputElement>('#f-label-0')!;
    label.value = '  ';
    label.dispatchEvent(new Event('input'));
    const opts = el.querySelector<HTMLTextAreaElement>('#f-opt-1')!;
    opts.value = 'Solo una';
    opts.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.textContent).toContain('Escribe la etiqueta del campo.');
    expect(el.textContent).toContain('Indica al menos dos opciones');
    button('Guardar campos')!.click();
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Revisa los campos');
    http.expectNone(`${URL}/fields`);
  });

  it('enviar a revisión exige firmantes decididos y cambios guardados', () => {
    const decided = detail({ signers: [{ role: 'PATIENT', required: true, position: 1 }, { role: 'WITNESS', required: false, position: 2 }] });
    const a = setup(['template:manage']);
    expect(a.button('Enviar a revisión')!.disabled).toBe(true);
    TestBed.resetTestingModule();
    const b = setup(['template:manage'], decided);
    expect(b.button('Enviar a revisión')!.disabled).toBe(false);
    const f = b.el.querySelector<HTMLInputElement>('#f-label-0')!;
    f.value = 'Cambio sin guardar';
    f.dispatchEvent(new Event('input'));
    b.fixture.detectChanges();
    expect(b.button('Enviar a revisión')!.disabled).toBe(true);
  });

  it('enviar a revisión confirma el efecto y llama a submit', () => {
    const decided = detail({ signers: [{ role: 'PATIENT', required: true, position: 1 }, { role: 'WITNESS', required: false, position: 2 }] });
    const { el, fixture, button } = setup(['template:manage'], decided);
    button('Enviar a revisión')!.click();
    fixture.detectChanges();
    const dialog = el.querySelector('[role="dialog"]')!;
    expect(dialog.textContent).toContain('ya no podrás editar');
    Array.from(dialog.querySelectorAll('button')).find((b) => b.textContent?.includes('Enviar a revisión'))!.click();
    const req = http.expectOne(`${URL}/submit`);
    req.flush(detail({ status: 'IN_REVIEW' }));
    fixture.detectChanges();
    expect(el.querySelector('[role="status"]')?.textContent).toContain('La versión se envió a revisión.');
    expect(el.querySelector('[role="dialog"]')).toBeNull();
  });

  it('aprobar queda deshabilitado hasta marcar la confirmación y manda las fechas', () => {
    const { el, fixture, button } = setup(['template:manage', 'template:approve'], detail({ status: 'IN_REVIEW' }));
    button('Aprobar')!.click();
    fixture.detectChanges();
    const dialog = el.querySelector('[role="dialog"]')!;
    expect(dialog.textContent).toContain('los documentos nuevos');
    expect(dialog.textContent).toContain('conservan su versión original');
    const approve = Array.from(dialog.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === 'Aprobar')!;
    expect(approve.disabled).toBe(true);
    expect(el.querySelector<HTMLLabelElement>('label[for="confirm-signers"]')?.textContent).toContain('Confirmo las firmas y su obligatoriedad');

    const from = el.querySelector<HTMLInputElement>('#valid-from')!;
    from.value = '2026-04-01';
    from.dispatchEvent(new Event('input'));
    const box = el.querySelector<HTMLInputElement>('#confirm-signers')!;
    box.checked = true;
    box.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(approve.disabled).toBe(false);
    approve.click();
    const req = http.expectOne(`${URL}/approve`);
    expect(req.request.body).toEqual({ signersConfirmed: true, validFrom: '2026-04-01', validUntil: null });
    req.flush(detail({ status: 'CURRENT', approvedAt: '2026-04-01T10:00:00Z' }));
    fixture.detectChanges();
    expect(el.querySelector('[role="status"]')?.textContent).toContain('Versión aprobada');
  });

  it('sin template:approve no aparecen aprobar ni devolver', () => {
    const { el } = setup(['template:manage'], detail({ status: 'IN_REVIEW' }));
    expect(el.textContent).not.toContain('Aprobar');
    expect(el.textContent).not.toContain('Devolver a borrador');
  });

  it('devolver exige un motivo y lo envía', () => {
    const { el, fixture, button } = setup(['template:approve'], detail({ status: 'IN_REVIEW' }));
    button('Devolver a borrador')!.click();
    fixture.detectChanges();
    const go = Array.from(el.querySelectorAll<HTMLButtonElement>('[role="dialog"] button')).find((b) => b.textContent?.trim() === 'Devolver')!;
    expect(go.disabled).toBe(true);
    const reason = el.querySelector<HTMLTextAreaElement>('#return-reason')!;
    reason.value = 'Falta una opción';
    reason.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    go.click();
    const req = http.expectOne(`${URL}/return`);
    expect(req.request.body).toEqual({ reason: 'Falta una opción' });
    req.flush(detail());
  });

  it('desactivar y reactivar según el estado', () => {
    const cur = setup(['template:approve'], detail({ status: 'CURRENT', approvedAt: '2026-04-01T10:00:00Z' }));
    expect(cur.button('Desactivar versión')).toBeDefined();
    expect(cur.button('Reactivar versión')).toBeUndefined();
    cur.button('Desactivar versión')!.click();
    cur.fixture.detectChanges();
    expect(cur.el.querySelector('[role="dialog"]')?.textContent).toContain('no cambian');
    TestBed.resetTestingModule();
    const inactive = setup(['template:approve'], detail({ status: 'INACTIVE', approvedAt: '2026-04-01T10:00:00Z' }));
    expect(inactive.button('Reactivar versión')).toBeDefined();
    TestBed.resetTestingModule();
    const neverApproved = setup(['template:approve'], detail({ status: 'INACTIVE' }));
    expect(neverApproved.button('Reactivar versión')).toBeUndefined();
  });

  it('muestra el detalle del backend si la acción falla', () => {
    const { el, fixture, button } = setup(['template:approve'], detail({ status: 'CURRENT', approvedAt: '2026-04-01T10:00:00Z' }));
    button('Desactivar versión')!.click();
    fixture.detectChanges();
    Array.from(el.querySelectorAll<HTMLButtonElement>('[role="dialog"] button')).find((b) => b.textContent?.trim() === 'Desactivar')!.click();
    http.expectOne(`${URL}/deactivate`).flush({ detail: 'Estado inválido.' }, { status: 409, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Estado inválido.');
  });

  describe('Mapa de campos y PDF base', () => {
    async function pick(fixture: { detectChanges(): void }, el: HTMLElement, content: string) {
      const input = el.querySelector<HTMLInputElement>('#fieldmap-file')!;
      const file = new File([content], 'mapa.json', { type: 'application/json' });
      Object.defineProperty(input, 'files', { value: { 0: file, length: 1, item: (i: number) => (i === 0 ? file : null) }, configurable: true });
      input.dispatchEvent(new Event('change'));
      fixture.detectChanges();
    }
    // Deterministic: waits for the real FileReader to finish (its own loadend event), never for a fixed delay.
    // A timer raced the file IO and failed whenever the full suite loaded the machine.
    let reads: Promise<void>[] = [];
    beforeEach(() => {
      reads = [];
      const readAsText = FileReader.prototype.readAsText;
      vi.spyOn(FileReader.prototype, 'readAsText').mockImplementation(function (this: FileReader, blob: Blob) {
        reads.push(new Promise<void>((done) => this.addEventListener('loadend', () => done(), { once: true })));
        return readAsText.call(this, blob);
      });
    });
    afterEach(() => vi.restoreAllMocks());
    const flushAsync = async () => {
      await Promise.all(reads);
      await Promise.resolve(); // the component's continuation after its awaited read
      await Promise.resolve();
    };
    const attach = (b: (t: string) => HTMLButtonElement | undefined) => b('Adjuntar mapa y generar PDF base')!;

    it('muestra los datos de un mapa persistido con huellas cortas', () => {
      const { el } = setup(['template:manage'], detail({ fidelity: PERSISTED }));
      const panel = el.querySelector('.fidelity')!;
      expect(panel.textContent).toContain('Mapa de campos y PDF base');
      expect(panel.textContent).toContain('Persistido en esta versión');
      expect(panel.textContent).toContain('LibreOffice 24.2');
      expect(panel.textContent).toContain('Ana Gestora');
      const codes = Array.from(panel.querySelectorAll('code'));
      expect(codes.map((c) => c.textContent?.trim())).toEqual(['e'.repeat(12), 'd'.repeat(12), 'c'.repeat(12)]);
      expect(codes[1].getAttribute('title')).toBe('d'.repeat(64));
      expect(panel.textContent).toContain('DOCX original');
      expect(panel.textContent).toContain('PDF base');
      expect(panel.querySelectorAll('a[download]').length).toBe(2);
    });

    it('estado NONE y LEGACY', () => {
      const none = setup(['template:manage']);
      expect(none.el.querySelector('.fidelity')!.textContent).toContain('Sin mapa (formato estructurado)');
      expect(none.el.querySelector('.fidelity code')).toBeNull();
      TestBed.resetTestingModule();
      const legacy = setup(['template:manage'], detail({ fidelity: fidelity({ state: 'LEGACY', fields: 3 }) }));
      expect(legacy.el.querySelector('.fidelity')!.textContent).toContain('no es autónomo');
    });

    it('adjunta el mapa con PUT del JSON parseado y refresca', async () => {
      const { el, fixture, button } = setup(['template:manage']);
      await pick(fixture, el, '{"fields":[{"key":"a"}]}');
      attach(button).click();
      await flushAsync();
      const req = http.expectOne(`${URL}/fieldmap`);
      expect(req.request.method).toBe('PUT');
      expect(req.request.body).toEqual({ fields: [{ key: 'a' }] });
      req.flush(detail({ fidelity: PERSISTED }));
      fixture.detectChanges();
      expect(el.querySelector('.fidelity [role="status"]')?.textContent).toContain('Mapa y PDF base guardados en esta versión.');
      expect(el.querySelector('.fidelity')!.textContent).toContain('Persistido en esta versión');
    });

    it('rechaza un archivo que no es JSON sin enviar nada', async () => {
      const { el, fixture, button } = setup(['template:manage']);
      await pick(fixture, el, 'no es json {');
      attach(button).click();
      await flushAsync();
      fixture.detectChanges();
      http.expectNone(`${URL}/fieldmap`);
      expect(el.querySelector('.fidelity [role="alert"]')?.textContent).toContain('El archivo no es un JSON válido.');
    });

    it('muestra el detalle del servidor si falla el adjunto', async () => {
      const { el, fixture, button } = setup(['template:manage']);
      await pick(fixture, el, '{}');
      attach(button).click();
      await flushAsync();
      http.expectOne(`${URL}/fieldmap`).flush({ detail: 'La versión ya fue aprobada.' }, { status: 409, statusText: 'x' });
      fixture.detectChanges();
      expect(el.querySelector('.fidelity [role="alert"]')?.textContent).toContain('La versión ya fue aprobada.');
    });

    it('versión fijada: sin selector de archivo y con aviso', () => {
      const { el } = setup(['template:manage', 'template:approve'], detail({ status: 'CURRENT', approvedAt: '2026-04-01T10:00:00Z', fidelity: { ...PERSISTED, frozen: true } }));
      expect(el.querySelector('#fieldmap-file')).toBeNull();
      expect(el.querySelector('.fidelity')!.textContent).toContain('Fijados: esta versión ya fue aprobada. Para cambiar el mapa suba una versión nueva.');
    });

    it('verificar integridad lista los controles y marca los fallos', () => {
      const { el, fixture, button } = setup(['template:manage'], detail({ fidelity: PERSISTED }));
      button('Verificar integridad')!.click();
      const req = http.expectOne(`${URL}/fidelity/verify`);
      expect(req.request.method).toBe('GET');
      req.flush({ ok: false, checks: [{ name: 'PDF base', ok: true, detail: 'coincide' }, { name: 'Mapa', ok: false, detail: 'huella distinta' }] });
      fixture.detectChanges();
      const items = el.querySelectorAll('.fidelity__checks li');
      expect(items.length).toBe(2);
      expect(items[1].textContent).toContain('Falla');
      expect(items[1].textContent).toContain('huella distinta');
      expect(el.querySelector('.fidelity [role="alert"]')).not.toBeNull();
    });

    it('aprobar con activos que no verifican muestra el 409 del servidor', () => {
      const { el, fixture, button } = setup(['template:manage', 'template:approve'], detail({ status: 'IN_REVIEW', fidelity: PERSISTED }));
      button('Aprobar')!.click();
      fixture.detectChanges();
      const box = el.querySelector<HTMLInputElement>('#confirm-signers')!;
      box.checked = true;
      box.dispatchEvent(new Event('change'));
      fixture.detectChanges();
      Array.from(el.querySelectorAll<HTMLButtonElement>('[role="dialog"] button')).find((b) => b.textContent?.trim() === 'Aprobar')!.click();
      http.expectOne(`${URL}/approve`).flush({ detail: 'El PDF base no coincide con su huella.' }, { status: 409, statusText: 'x' });
      fixture.detectChanges();
      expect(el.textContent).toContain('El PDF base no coincide con su huella.');
    });
  });

  it('error de carga ofrece reintentar', () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 't1', versionId: 'v1' }) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(['template:manage']);
    const fixture = TestBed.createComponent(VersionReviewPage);
    fixture.detectChanges();
    http.expectOne(URL).flush({}, { status: 500, statusText: 'x' });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    el.querySelector<HTMLButtonElement>('sn-state button')!.click();
    fixture.detectChanges();
    http.expectOne(URL).flush(detail());
  });

  describe('revisión del importador', () => {
    const REVIEW = {
      review: {
        fields: [
          { key: 'campo_a', label: 'Campo A', type: 'TEXT', recognized: true },
          { key: 'campo_b', label: 'Campo B', type: 'TEXT', recognized: false },
        ],
        signers: [], selections: [], dates: [], signatureBoxes: [], notes: [],
      },
      pdfSignatures: [],
      pdfMeasured: false,
    };

    it('no consulta la revisión hasta que se pide y la muestra al pedirla', () => {
      const { el, fixture, button } = setup(['template:manage']);
      expect(el.querySelector('app-import-review-panel')).toBeNull();
      button('Ver revisión del importador')!.click();
      http.expectOne(`${URL}/import-review`).flush(REVIEW);
      fixture.detectChanges();
      expect(el.querySelector('app-import-review-panel')).not.toBeNull();
      expect(el.textContent).toContain('Pendiente de revisión');
    });

    it('descartar un campo sugerido lo quita del editor sin guardar hasta pulsar Guardar campos', () => {
      const { el, fixture, button } = setup(['template:manage']);
      button('Ver revisión del importador')!.click();
      http.expectOne(`${URL}/import-review`).flush(REVIEW);
      fixture.detectChanges();
      expect(el.querySelectorAll('.editor-row').length).toBeGreaterThanOrEqual(2);
      const before = el.querySelectorAll('h3 code').length;
      button('Descartar campo')!.click();
      fixture.detectChanges();
      expect(el.querySelectorAll('h3 code').length).toBe(before - 1);
      expect(el.textContent).toContain('Pulsa «Guardar campos»');
      http.expectNone(`${URL}/fields`);
    });

    it('un error al leer la revisión se anuncia como alerta', () => {
      const { el, fixture, button } = setup(['template:manage']);
      button('Ver revisión del importador')!.click();
      http.expectOne(`${URL}/import-review`).flush({ message: 'x' }, { status: 500, statusText: 'err' });
      fixture.detectChanges();
      expect(el.querySelector('[role="alert"]')?.textContent).toContain('error en el servidor');
    });

    it('quien no gestiona plantillas no ve la revisión', () => {
      const { el } = setup(['document:issue']);
      expect(el.textContent).not.toContain('Ver revisión del importador');
    });
  });
});
