import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { signInWith } from '../../../core/auth/testing';
import { CLINICAL_ROUTES } from '../clinical.routes';
import { OPEN_ENCOUNTER, PATIENT, summary } from './clinical-fixtures';
import { ClinicalRecordPage } from './clinical-record.page';
import { ODONTOGRAM_ENABLED } from './odontogram-feature';

const SUMMARY_URL = '/api/patients/p1/clinical-record';

describe('ClinicalRecordPage', () => {
  let http: HttpTestingController;

  function setup(permissions: string[], patient: object = PATIENT) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: ODONTOGRAM_ENABLED, useValue: true }],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
    const fixture = TestBed.createComponent(ClinicalRecordPage);
    fixture.componentRef.setInput('id', 'p1');
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    http.expectOne('/api/patients/p1').flush(patient);
    return {
      fixture,
      el,
      flushSummary: (body: object) => {
        http.expectOne(SUMMARY_URL).flush(body);
        fixture.detectChanges();
      },
    };
  }

  afterEach(() => http.verify());

  it('la primera versión no ofrece el odontograma', () => {
    TestBed.overrideProvider(ODONTOGRAM_ENABLED, { useValue: false });
    const { el, flushSummary } = setup(['clinical:read']);
    flushSummary(summary());
    expect(el.textContent).toContain('Anamnesis');
    expect(el.textContent).not.toContain('Odontograma');
  });

  it('historia no abierta: ofrece abrirla solo con clinical:write y al abrirla muestra la historia', () => {
    const { fixture, el, flushSummary } = setup(['clinical:read', 'clinical:write']);
    flushSummary({ opened: false });
    expect(el.textContent).toContain('La historia clínica aún no está abierta');
    el.querySelector<HTMLButtonElement>('button.sn-btn--gold')!.click();
    const req = http.expectOne((r) => r.url === SUMMARY_URL && r.method === 'POST');
    req.flush(summary());
    fixture.detectChanges();
    expect(el.textContent).toContain('Alertas clínicas');
    expect(el.textContent).not.toContain('La historia clínica aún no está abierta');
  });

  it('historia no abierta sin clinical:write no muestra el botón de abrir', () => {
    const { el, flushSummary } = setup(['clinical:read']);
    flushSummary({ opened: false });
    expect(el.textContent).not.toContain('Abrir historia clínica');
    expect(el.textContent).toContain('no abrirlas');
  });

  it('muestra la banda de alertas con alergias, medicamentos y condiciones', () => {
    const { el, flushSummary } = setup(['clinical:read']);
    flushSummary(summary());
    const band = el.querySelector('section.alerts')!;
    expect(band.textContent).toContain('Penicilina');
    expect(band.textContent).toContain('Warfarina');
    expect(band.textContent).toContain('Hipertensión');
    expect(el.querySelector('h1')?.textContent).toContain('Historia clínica');
    expect(el.textContent).not.toContain('Sonrisa');
  });

  it('la banda de alertas sigue visible al cambiar de sección', () => {
    const { fixture, el, flushSummary } = setup(['clinical:read']);
    flushSummary(summary());
    el.querySelector<HTMLButtonElement>('#tab-linea')!.click();
    fixture.detectChanges();
    http.expectOne((r) => r.url === `${SUMMARY_URL}/timeline`).flush({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    expect(el.querySelector('section.alerts')).not.toBeNull();
    expect(el.textContent).toContain('Línea de tiempo');
  });

  it('paciente inactivo: solo lectura (sin botón para abrir historia)', () => {
    const { el, flushSummary } = setup(['clinical:read', 'clinical:write'], { ...PATIENT, status: 'INACTIVE' });
    flushSummary({ opened: false });
    expect(el.textContent).toContain('solo lectura');
    expect(el.textContent).not.toContain('Abrir historia clínica');
  });

  it('403 al cargar muestra el mensaje del backend', () => {
    const { fixture, el } = setup(['clinical:read']);
    http.expectOne(SUMMARY_URL).flush({ detail: 'Acceso denegado a la historia.' }, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Acceso denegado a la historia.');
  });

  it('la pestaña Documentos solo aparece con document:read o document:issue', () => {
    const a = setup(['clinical:read']);
    a.flushSummary(summary());
    expect(a.el.querySelector('#tab-documentos')).toBeNull();
    expect([...a.el.querySelectorAll('#section-select option')].map((o) => o.textContent)).not.toContain('Documentos');
  });

  it('la pestaña Documentos muestra los documentos de la historia (mismo SHA-256 oficial)', () => {
    const { fixture, el, flushSummary } = setup(['clinical:read', 'document:read']);
    flushSummary(summary());
    el.querySelector<HTMLButtonElement>('#tab-documentos')!.click();
    fixture.detectChanges();
    const req = http.expectOne((r) => r.url === '/api/patient-documents');
    expect(req.request.params.get('patientId')).toBe('p1');
    req.flush([
      {
        id: 'd1', status: 'FIRMADO', templateCode: 'X', templateName: 'Formato sintetico', versionNo: 1,
        createdAt: '2026-12-10T10:00:00Z', issuedAt: null, completedAt: null, documentSetId: null,
        classification: 'HISTORY', linkScope: 'HISTORY', finalPdfSha256: 'c'.repeat(64), unsignedPdfSha256: null, participants: [],
      },
    ]);
    fixture.detectChanges();
    expect(el.querySelector('sn-linked-documents')!.textContent).toContain('Formato sintetico');
    expect(el.querySelector('.ld__sha')!.getAttribute('title')).toBe('c'.repeat(64));
  });

  it('la pestaña Ortodoncia está junto a las demás, con clinical:read, y carga los datos de ortodoncia', () => {
    const { fixture, el, flushSummary } = setup(['clinical:read']);
    flushSummary(summary());
    expect([...el.querySelectorAll('#section-select option')].map((o) => o.textContent)).toContain('Ortodoncia');
    el.querySelector<HTMLButtonElement>('#tab-ortodoncia')!.click();
    fixture.detectChanges();
    http.expectOne(`${SUMMARY_URL}/orthodontics`).flush({
      recordId: 'r1', canWrite: false, canConfirm: false,
      config: { classOptions: null, scopeOptions: [], minJustificationChars: 1, minPrintedChars: 1, printedMaxChars: 40 },
      fields: [], confirmedCount: 0, pendingKeys: [],
    });
    fixture.detectChanges();
    expect(el.querySelector('sn-orthodontics-section')!.textContent).toContain('Datos clínicos de ortodoncia');
  });

  it('pasa la atención abierta del autor a las secciones de otro bloque', () => {
    const { fixture, el, flushSummary } = setup(['clinical:read', 'clinical:write']);
    flushSummary(summary({ openEncounter: OPEN_ENCOUNTER }));
    el.querySelector<HTMLButtonElement>('#tab-odontograma')!.click();
    fixture.detectChanges();
    const section = fixture.debugElement.query((d) => d.name === 'sn-odontogram-section');
    expect(section.componentInstance.openEncounterId()).toBe('e1');
    expect(section.componentInstance.canWrite()).toBe(true);
    // Requests of the other block's section are out of scope here.
    http.match((r) => r.url.includes('odontogram') || r.url.includes('tooth-conditions'));
  });
});

describe('Ruta de historia clínica', () => {
  let http: HttpTestingController;

  function configure(permissions: string[]) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter(
          [
            { path: 'pacientes/:id/historia', loadChildren: () => CLINICAL_ROUTES },
            { path: 'sin-acceso', children: [] },
          ],
          withComponentInputBinding(),
        ),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
  }

  afterEach(() => http.verify());

  it('sin clinical:read la ruta redirige a sin-acceso', async () => {
    configure(['patient:read']);
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/pacientes/p1/historia');
    expect(TestBed.inject(Router).url).toBe('/sin-acceso');
    http.expectNone('/api/patients/p1');
  });

  it('con clinical:read carga la historia del paciente de la URL', async () => {
    configure(['clinical:read']);
    const harness = await RouterTestingHarness.create();
    const nav = harness.navigateByUrl('/pacientes/p1/historia');
    await nav;
    http.expectOne('/api/patients/p1').flush(PATIENT);
    http.expectOne(SUMMARY_URL).flush({ opened: false });
    harness.detectChanges();
    expect((harness.routeNativeElement as HTMLElement).textContent).toContain('Historia clínica');
  });
});
