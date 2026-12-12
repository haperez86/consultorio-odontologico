import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { VersionDetail } from '../document.models';
import { VersionReviewPage } from './version-review.page';

const URL = '/api/document-templates/t1/versions/v1';

function detail(o: { status?: string; intact?: boolean; approvedAt?: string | null; signers?: VersionDetail['signers'] } = {}): VersionDetail {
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
});
