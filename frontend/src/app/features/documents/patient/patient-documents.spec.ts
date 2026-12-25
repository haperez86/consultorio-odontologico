import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signInWith } from '../../../core/auth/testing';
import { ApprovalView, ClinicalValuesView, ParticipantView, PatientDocument, RepresentationView, SignRequest } from '../document.models';
import { DocumentDetailPage } from './document-detail.page';
import { NewDocumentPage } from './new-document.page';
import { PatientDocumentsPage } from './patient-documents.page';
import { SignSheetComponent } from './sign-sheet.component';

const CLINICAL_URL = '/api/patient-documents/d1/clinical-values';
const NO_CLINICAL: ClinicalValuesView = { applies: false, ready: false, missing: [], values: [], snapshot: null };

const PATIENT = {
  id: 'p1', documentType: 'CC', documentNumber: '0000001', firstName: 'Paciente', lastName: 'Sintetico',
  birthDate: '2018-05-10', age: 8, minor: true, needsRepresentative: false, status: 'ACTIVE',
};

function participant(over: Partial<ParticipantView>): ParticipantView {
  return {
    id: 'pt1', role: 'PATIENT', fullName: 'Paciente Sintetico', documentType: 'CC', documentNumber: '0000001',
    relationship: null, required: true, position: 1, status: 'PENDING', decidedAt: null, userId: null, representation: null, ...over,
  };
}

function representation(over: Partial<RepresentationView>): RepresentationView {
  return {
    state: 'VIGENTE', valid: true, validFrom: '2026-01-01', validUntil: '2027-01-01', openEnded: false,
    evaluatedOn: '2026-12-15', atSigning: false, message: '', ...over,
  };
}

function approvalView(over: Partial<ApprovalView> = {}): ApprovalView {
  return {
    state: 'NOT_REQUIRED', required: false, message: '', canDecide: false, blockers: [], checklist: [], automaticChecks: [],
    current: null, integrityOk: true, changed: [], clinicTimeZone: 'America/Bogota', signingEnabled: true, ...over,
  };
}

function document(over: Partial<PatientDocument> = {}): PatientDocument {
  return {
    id: 'd1', patientId: 'p1', status: 'BORRADOR', templateId: 't1', templateCode: 'X', templateName: 'Formato sintetico',
    versionNo: 1, documentSetId: null, encounterId: null, treatmentItemId: null, createdAt: '2026-12-12T10:00:00Z',
    issuedAt: null, unsignedPdfSha256: null, finalPdfSha256: null, completedAt: null, annulledAt: null, annulReason: null,
    fieldValues: {}, participants: [participant({})], events: [{ type: 'CREATED', participantId: null, occurredAt: '2026-12-12T10:00:00Z' }],
    decisions: [], sessionEntries: [],
    fields: [
      { key: 'obs', label: 'Observaciones', type: 'TEXT', required: true, source: 'MANUAL', options: null },
      { key: 'photos', label: 'Fotografías', type: 'DECISION', required: false, source: 'MANUAL', options: null },
    ],
    ...over,
  };
}

describe('Documentos del paciente', () => {
  let http: HttpTestingController;

  function setup(permissions: string[]) {
    TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', children: [] }]), provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    signInWith(permissions);
  }

  afterEach(() => {
    // La lista y el detalle consultan además el catálogo para nombrar el tipo (se comprueba en documents-redesign.spec.ts).
    http.match('/api/document-templates');
    http.verify();
  });

  describe('lista', () => {
    function open(permissions: string[]) {
      setup(permissions);
      const fixture = TestBed.createComponent(PatientDocumentsPage);
      fixture.componentRef.setInput('id', 'p1');
      fixture.detectChanges();
      return { fixture, el: fixture.nativeElement as HTMLElement };
    }

    it('muestra los documentos con su estado y la acción de crear solo con document:issue', () => {
      const { fixture, el } = open(['document:read', 'document:issue']);
      http.expectOne('/api/patient-documents?patientId=p1').flush([
        { id: 'd1', status: 'FIRMADO', templateCode: 'X', templateName: 'Formato sintetico', versionNo: 2, createdAt: '2026-12-12T10:00:00Z', issuedAt: null, completedAt: null, documentSetId: null },
      ]);
      fixture.detectChanges();
      expect(el.textContent).toContain('Formato sintetico');
      expect(el.textContent).toContain('Firmado');
      expect(el.querySelector('a[href="/pacientes/p1/documentos/nuevo"]')).not.toBeNull();
    });

    it('sin document:issue no ofrece crear y muestra el estado vacío', () => {
      const { fixture, el } = open(['document:read']);
      http.expectOne('/api/patient-documents?patientId=p1').flush([]);
      fixture.detectChanges();
      expect(el.textContent).toContain('Aún no hay documentos');
      expect(el.querySelector('a[href="/pacientes/p1/documentos/nuevo"]')).toBeNull();
    });

    it('muestra el error con la opción de reintentar', () => {
      const { fixture, el } = open(['document:read']);
      http.expectOne('/api/patient-documents?patientId=p1').flush({ detail: 'x' }, { status: 500, statusText: 'err' });
      fixture.detectChanges();
      expect(el.querySelector('[role="alert"]')).not.toBeNull();
      expect(el.textContent).toContain('Reintentar');
    });
  });

  describe('nuevo documento', () => {
    const CATALOG = [
      { id: 't1', code: 'X', name: 'Formato sintetico', docClass: 'PROCEDURE_CONSENT', active: true, currentVersionId: 'v1', currentVersionNo: 1, approvedAt: null, latestVersionId: 'v1', latestVersionNo: 1, latestStatus: 'CURRENT' },
      { id: 't2', code: 'Y', name: 'Sin version vigente', docClass: 'OTHER', active: true, currentVersionId: null, currentVersionNo: null, approvedAt: null, latestVersionId: null, latestVersionNo: null, latestStatus: null },
    ];

    function open(minor: boolean, representatives: object[], planItems: object[] = []) {
      setup(['document:issue', 'document:sign', 'document:read', 'template:manage', 'patient:read', 'service:read']);
      const fixture = TestBed.createComponent(NewDocumentPage);
      fixture.componentRef.setInput('id', 'p1');
      fixture.detectChanges();
      http.expectOne('/api/patients/p1').flush({ ...PATIENT, minor });
      http.expectOne('/api/document-templates').flush(CATALOG);
      http.expectOne((r) => r.url === '/api/services').flush([]);
      http.expectOne('/api/patients/p1/representatives').flush(representatives);
      http.expectOne('/api/patients/p1/clinical-record/treatment-plans').flush(
        planItems.length > 0 ? [{ id: 'pl1', title: 'Plan sintetico', status: 'PROPUESTO' }] : [],
      );
      if (planItems.length > 0) {
        http.expectOne('/api/patients/p1/clinical-record/treatment-plans/pl1').flush({
          id: 'pl1', title: 'Plan sintetico', status: 'PROPUESTO', items: planItems,
        });
      }
      fixture.detectChanges();
      return { fixture, el: fixture.nativeElement as HTMLElement };
    }

    const VERIFIED = { status: 'VERIFIED', verified: true, message: '' };

    function pick(fixture: ReturnType<typeof open>['fixture'], el: HTMLElement, signers: object[], professionalStatus: object = VERIFIED) {
      el.querySelector<HTMLInputElement>('input[type="radio"][name="template"]')!.click();
      fixture.detectChanges();
      http.expectOne('/api/document-templates/t1/versions/v1').flush({
        templateId: 't1', templateCode: 'X', templateName: 'Formato sintetico', version: {}, contentIntact: true,
        hasSessionControls: false, fields: [], signers, suggestedSigners: [],
      });
      if (signers.some((s) => ['DENTIST', 'ORTHODONTIST'].includes((s as { role: string }).role))) {
        http.expectOne('/api/patient-documents/professional-status').flush(professionalStatus);
      }
      fixture.detectChanges();
    }

    it('ofrece solo formatos con versión vigente', () => {
      const { el } = open(false, []);
      expect(el.textContent).toContain('Formato sintetico');
      expect(el.textContent).not.toContain('Sin version vigente');
    });

    it('un menor sin representante activo no puede crear y se le indica cómo seguir', () => {
      const { fixture, el } = open(true, []);
      pick(fixture, el, [{ role: 'PATIENT', required: true, position: 1 }]);
      expect(el.textContent).toContain('no tiene representante activo');
      expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(true);
    });

    it('envía el representante elegido y nunca decide un testigo que la plantilla no define', () => {
      const { fixture, el } = open(true, [{ id: 'r1', fullName: 'Representante Sintetico', relationship: 'Madre', active: true }]);
      pick(fixture, el, [{ role: 'PATIENT', required: true, position: 1 }, { role: 'DENTIST', required: true, position: 2 }]);
      expect(el.textContent).not.toContain('Testigo');
      const select = el.querySelector<HTMLSelectElement>('#rep')!;
      select.value = 'r1';
      select.dispatchEvent(new Event('change'));
      fixture.detectChanges();
      const submit = el.querySelector<HTMLButtonElement>('button[type="submit"]')!;
      expect(submit.disabled).toBe(false);
      submit.click();
      const req = http.expectOne('/api/patient-documents');
      expect(req.request.method).toBe('POST');
      expect(req.request.body.participants.map((p: { role: string }) => p.role)).toEqual(['PATIENT', 'DENTIST', 'LEGAL_REPRESENTATIVE']);
      expect(req.request.body.participants[2].representativeId).toBe('r1');
      req.flush(document());
    });

    it('deshabilita los representantes inactivos, vencidos o aún no vigentes y explica el motivo', () => {
      const { fixture, el } = open(true, [
        { id: 'r1', fullName: 'Rep Vigente', relationship: 'Madre', active: true, validFrom: '2000-01-01', validUntil: null },
        { id: 'r2', fullName: 'Rep Vencida', relationship: 'Tío', active: true, validFrom: '2000-01-01', validUntil: '2001-06-14' },
        { id: 'r3', fullName: 'Rep Futura', relationship: 'Tía', active: true, validFrom: '2999-02-03', validUntil: null },
        { id: 'r4', fullName: 'Rep Inactiva', relationship: 'Abuela', active: false, validFrom: '2000-01-01', validUntil: null },
      ]);
      pick(fixture, el, [{ role: 'PATIENT', required: true, position: 1 }]);
      const opts = Array.from(el.querySelectorAll<HTMLOptionElement>('#rep option')).slice(1);
      expect(opts.map((o) => o.disabled)).toEqual([false, true, true, true]);
      expect(el.textContent).toContain('Vencida el 14/06/2001');
      expect(el.textContent).toContain('Aún no vigente (desde 03/02/2999)');
      expect(el.textContent).toContain('Inactiva');
      expect(el.textContent).toContain('sin fecha de fin');
      expect(el.querySelector('[data-testid="no-valid-rep"]')).toBeNull();
    });

    it('si ningún representante está vigente muestra el estado vacío y no permite crear', () => {
      const { fixture, el } = open(true, [
        { id: 'r2', fullName: 'Rep Vencida', relationship: 'Tío', active: true, validFrom: '2000-01-01', validUntil: '2001-06-14' },
      ]);
      pick(fixture, el, [{ role: 'PATIENT', required: true, position: 1 }]);
      expect(el.querySelector('[data-testid="no-valid-rep"]')!.textContent).toContain('Ningún representante tiene la representación vigente');
      expect(el.querySelector('[data-testid="no-valid-rep"] a')).not.toBeNull();
      expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(true);
    });

    it('sin plan de tratamiento no ofrece vincular y no envía treatmentItemId', () => {
      const { fixture, el } = open(false, []);
      expect(el.querySelector('[data-testid="plan-item"]')).toBeNull();
      pick(fixture, el, [{ role: 'PATIENT', required: true, position: 1 }, { role: 'DENTIST', required: true, position: 2 }]);
      el.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
      const req = http.expectOne('/api/patient-documents');
      expect(req.request.body.treatmentItemId).toBeNull();
      req.flush(document());
    });

    it('vincula el procedimiento elegido del plan de tratamiento y solo ofrece los abiertos', () => {
      const { fixture, el } = open(false, [], [
        { id: 'i1', seq: 1, description: 'Conducto sintetico', status: 'PENDIENTE', toothCode: 36 },
        { id: 'i2', seq: 2, description: 'Hecho', status: 'REALIZADO', toothCode: 16 },
      ]);
      const select = el.querySelector<HTMLSelectElement>('[data-testid="plan-item"]')!;
      expect([...select.options].map((o) => o.textContent?.trim())).toEqual(['Sin vincular', 'Plan sintetico · 1. Conducto sintetico (diente 36)']);
      select.value = 'i1';
      select.dispatchEvent(new Event('change'));
      pick(fixture, el, [{ role: 'PATIENT', required: true, position: 1 }, { role: 'DENTIST', required: true, position: 2 }]);
      el.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
      const req = http.expectOne('/api/patient-documents');
      expect(req.request.body.treatmentItemId).toBe('i1');
      req.flush(document());
    });

    it('sin perfil profesional verificado avisa qué falta y no deja crear el borrador', () => {
      const { fixture, el } = open(false, []);
      pick(fixture, el, [{ role: 'PATIENT', required: true, position: 1 }, { role: 'DENTIST', required: true, position: 2 }], {
        status: 'NOT_LINKED', verified: false, message: 'Falta asociar su usuario a un perfil profesional del consultorio.',
      });
      expect(el.textContent).toContain('Falta el perfil profesional');
      expect(el.textContent).toContain('Falta asociar su usuario');
      expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(true);
    });

    it('con el perfil verificado no muestra el aviso y permite crear', () => {
      const { fixture, el } = open(false, []);
      pick(fixture, el, [{ role: 'PATIENT', required: true, position: 1 }, { role: 'DENTIST', required: true, position: 2 }]);
      expect(el.textContent).not.toContain('Falta el perfil profesional');
      expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(false);
    });

    it('un testigo opcional solo se incluye si se marca, y entonces exige su nombre', () => {
      const { fixture, el } = open(false, []);
      pick(fixture, el, [{ role: 'PATIENT', required: true, position: 1 }, { role: 'WITNESS', required: false, position: 2 }]);
      expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(false);
      el.querySelector<HTMLInputElement>('input[type="checkbox"]')!.click();
      fixture.detectChanges();
      expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(true);
      const name = el.querySelector<HTMLInputElement>('#w-name')!;
      name.value = 'Testigo Sintetico';
      name.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      expect(el.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(false);
    });
  });

  describe('procedimiento obligatorio y registro desde el consentimiento (V23)', () => {
    const CATALOG = [
      { id: 't1', code: 'CONDUCTOS', name: 'Formato sintetico', docClass: 'PROCEDURE_CONSENT', active: true, currentVersionId: 'v1', currentVersionNo: 1, approvedAt: null, latestVersionId: 'v1', latestVersionNo: 1, latestStatus: 'CURRENT' },
    ];
    const PLANS = '/api/patients/p1/clinical-record/treatment-plans';
    const item = (id: string, seq: number, status = 'PENDIENTE') => ({ id, seq, description: `Procedimiento ${seq}`, status, toothCode: null });

    function open(opts: { plans: { id: string; title: string; status: string; items: object[] }[]; permissions?: string[]; query?: string }) {
      setup(opts.permissions ?? ['document:issue', 'document:sign', 'document:read', 'patient:read', 'service:read', 'clinical:write']);
      const fixture = TestBed.createComponent(NewDocumentPage);
      fixture.componentRef.setInput('id', 'p1');
      if (opts.query) {
        fixture.componentRef.setInput('treatmentItemId', opts.query);
      }
      fixture.detectChanges();
      http.expectOne('/api/patients/p1').flush({ ...PATIENT, minor: false });
      http.expectOne('/api/document-templates').flush(CATALOG);
      http.expectOne((r) => r.url === '/api/services').flush([{ id: 's1', name: 'Conductos', active: true, referencePrice: null }]);
      http.expectOne('/api/patients/p1/representatives').flush([]);
      flushPlans(opts.plans);
      fixture.detectChanges();
      return { fixture, el: fixture.nativeElement as HTMLElement };
    }

    function flushPlans(plans: { id: string; title: string; status: string; items: object[] }[]) {
      http.expectOne(PLANS).flush(plans.map((p) => ({ id: p.id, title: p.title, status: p.status })));
      for (const p of plans.filter((x) => x.status === 'PROPUESTO' || x.status === 'EN_CURSO')) {
        http.expectOne(`${PLANS}/${p.id}`).flush(p);
      }
    }

    /** Chooses the service and the (itemRequired) template through the rule set, like the real flow. */
    function chooseRequiredTemplate(fixture: ReturnType<typeof open>['fixture'], el: HTMLElement, itemRequired = true) {
      el.querySelector<HTMLInputElement>('.sn-chips input[type="checkbox"]')!.click();
      http.expectOne((r) => r.url === '/api/document-rules/resolve').flush({
        patientId: 'p1', serviceIds: ['s1'], minor: false, systemicCondition: null,
        items: [{
          templateId: 't1', code: 'CONDUCTOS', name: 'Formato sintetico', docClass: 'PROCEDURE_CONSENT', level: 'REQUIRED',
          currentVersionId: 'v1', currentVersionNo: 1, issuable: true, blockedReason: null, needsConfirmation: false, reasons: [],
          linkScope: 'TREATMENT_ITEM', itemRequired,
        }],
      });
      fixture.detectChanges();
      el.querySelector<HTMLInputElement>('input[type="radio"][name="template"]')!.click();
      fixture.detectChanges();
      http.expectOne('/api/document-templates/t1/versions/v1').flush({
        templateId: 't1', templateCode: 'CONDUCTOS', templateName: 'Formato sintetico', version: {}, contentIntact: true,
        hasSessionControls: false, fields: [], signers: [{ role: 'PATIENT', required: true, position: 1 }], suggestedSigners: [],
      });
      fixture.detectChanges();
    }

    const submitBtn = (el: HTMLElement) => el.querySelector<HTMLButtonElement>('button[type="submit"]')!;
    const typeIn = (el: HTMLElement, selector: string, value: string) => {
      const f = el.querySelector<HTMLInputElement>(selector)!;
      f.value = value;
      f.dispatchEvent(new Event('input'));
    };

    it('con itemRequired el procedimiento es obligatorio y bloquea Crear hasta elegirlo', () => {
      const { fixture, el } = open({ plans: [{ id: 'pl1', title: 'Plan sintetico', status: 'EN_CURSO', items: [item('i1', 1)] }] });
      chooseRequiredTemplate(fixture, el);
      expect(el.querySelector('[data-testid="item-required"]')!.textContent).toContain('Este formato requiere un procedimiento del plan de tratamiento.');
      expect(submitBtn(el).disabled).toBe(true);
      const select = el.querySelector<HTMLSelectElement>('[data-testid="plan-item"]')!;
      expect([...select.options].map((o) => o.textContent?.trim())[0]).toBe('Selecciona un procedimiento…');
      select.value = 'i1';
      select.dispatchEvent(new Event('change'));
      fixture.detectChanges();
      expect(submitBtn(el).disabled).toBe(false);
      submitBtn(el).click();
      const req = http.expectOne('/api/patient-documents');
      expect(req.request.body.treatmentItemId).toBe('i1');
      req.flush(document());
    });

    it('sin itemRequired el procedimiento sigue siendo opcional', () => {
      const { fixture, el } = open({ plans: [{ id: 'pl1', title: 'Plan sintetico', status: 'EN_CURSO', items: [item('i1', 1)] }] });
      chooseRequiredTemplate(fixture, el, false);
      expect(el.querySelector('[data-testid="item-required"]')).toBeNull();
      expect(submitBtn(el).disabled).toBe(false);
    });

    it('solo ofrece ítems PENDIENTE/EN_CURSO de planes PROPUESTO/EN_CURSO', () => {
      const { el } = open({
        plans: [
          { id: 'pl1', title: 'Plan abierto', status: 'PROPUESTO', items: [item('i1', 1), item('i2', 2, 'REALIZADO'), item('i3', 3, 'EN_CURSO')] },
          { id: 'pl2', title: 'Plan completado', status: 'COMPLETADO', items: [item('i4', 1)] },
          { id: 'pl3', title: 'Plan cancelado', status: 'CANCELADO', items: [item('i5', 1)] },
        ],
      });
      const labels = [...el.querySelectorAll<HTMLOptionElement>('[data-testid="plan-item"] option')].map((o) => o.textContent?.trim());
      expect(labels).toEqual(['Sin vincular', 'Plan abierto · 1. Procedimiento 1', 'Plan abierto · 3. Procedimiento 3']);
    });

    it('preselecciona el procedimiento del query param solo si es elegible', () => {
      const { fixture, el } = open({ plans: [{ id: 'pl1', title: 'Plan', status: 'EN_CURSO', items: [item('i1', 1)] }], query: 'i1' });
      expect(el.querySelector<HTMLSelectElement>('[data-testid="plan-item"]')!.value).toBe('i1');
      expect(fixture).toBeDefined();
    });

    it('ignora un query param ajeno o no elegible', () => {
      const { el } = open({ plans: [{ id: 'pl1', title: 'Plan', status: 'EN_CURSO', items: [item('i1', 1)] }], query: 'otro' });
      expect(el.querySelector<HTMLSelectElement>('[data-testid="plan-item"]')!.value).toBe('');
    });

    it('registra un procedimiento en el plan abierto con el formulario del plan y lo preselecciona', () => {
      const { fixture, el } = open({ plans: [{ id: 'pl1', title: 'Plan sintetico', status: 'PROPUESTO', items: [item('i1', 1)] }] });
      el.querySelector<HTMLButtonElement>('[data-testid="register-item"]')!.click();
      fixture.detectChanges();
      http.expectOne((r) => r.url === '/api/services').flush([]);
      fixture.detectChanges();
      expect(el.querySelector('#it-plan-title')).toBeNull();
      typeIn(el, '#it-desc', 'Procedimiento nuevo');
      el.querySelector('sn-plan-item-form form')!.dispatchEvent(new Event('submit'));
      const post = http.expectOne(`${PLANS}/pl1/items`);
      expect(post.request.method).toBe('POST');
      expect(post.request.body).toEqual({ description: 'Procedimiento nuevo', plannedSessions: 1 });
      post.flush({});
      flushPlans([{ id: 'pl1', title: 'Plan sintetico', status: 'PROPUESTO', items: [item('i1', 1), item('i9', 2)] }]);
      fixture.detectChanges();
      expect(el.querySelector('sn-plan-item-form')).toBeNull();
      expect(el.querySelector<HTMLSelectElement>('[data-testid="plan-item"]')!.value).toBe('i9');
    });

    it('sin plan abierto pide el nombre del plan (obligatorio) y crea plan e ítem juntos, sin inventar títulos', () => {
      const { fixture, el } = open({ plans: [] });
      expect(el.querySelector('[data-testid="no-items"]')).not.toBeNull();
      el.querySelector<HTMLButtonElement>('[data-testid="register-item"]')!.click();
      fixture.detectChanges();
      http.expectOne((r) => r.url === '/api/services').flush([]);
      fixture.detectChanges();
      typeIn(el, '#it-desc', 'Procedimiento nuevo');
      el.querySelector('sn-plan-item-form form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
      http.expectNone(PLANS);
      expect(el.querySelector('#it-plan-title-err')).not.toBeNull();
      typeIn(el, '#it-plan-title', 'Plan escrito por el usuario');
      el.querySelector('sn-plan-item-form form')!.dispatchEvent(new Event('submit'));
      const post = http.expectOne((r) => r.url === PLANS && r.method === 'POST');
      expect(post.request.body).toEqual({ title: 'Plan escrito por el usuario', items: [{ description: 'Procedimiento nuevo', plannedSessions: 1 }] });
      post.flush({ id: 'pl-new' });
      flushPlans([{ id: 'pl-new', title: 'Plan escrito por el usuario', status: 'PROPUESTO', items: [item('i-new', 1)] }]);
      fixture.detectChanges();
      expect(el.querySelector<HTMLSelectElement>('[data-testid="plan-item"]')!.value).toBe('i-new');
    });

    it('un error del plan se muestra en la hoja sin cerrarla ni crear nada más', () => {
      const { fixture, el } = open({ plans: [{ id: 'pl1', title: 'Plan', status: 'EN_CURSO', items: [] }] });
      el.querySelector<HTMLButtonElement>('[data-testid="register-item"]')!.click();
      fixture.detectChanges();
      http.expectOne((r) => r.url === '/api/services').flush([]);
      fixture.detectChanges();
      typeIn(el, '#it-desc', 'Procedimiento nuevo');
      el.querySelector('sn-plan-item-form form')!.dispatchEvent(new Event('submit'));
      http.expectOne(`${PLANS}/pl1/items`).flush({ detail: 'El plan ya no admite ítems.' }, { status: 409, statusText: 'Conflict' });
      fixture.detectChanges();
      expect(el.querySelector('sn-plan-item-form [role="alert"]')!.textContent).toContain('El plan ya no admite ítems.');
    });

    it('sin clinical:write no ofrece registrar procedimientos', () => {
      const { fixture, el } = open({ plans: [], permissions: ['document:issue', 'document:sign', 'document:read', 'patient:read', 'service:read'] });
      chooseRequiredTemplate(fixture, el);
      expect(el.querySelector('[data-testid="register-item"]')).toBeNull();
      expect(submitBtn(el).disabled).toBe(true);
    });
  });

  describe('hoja de firma', () => {
    function mount(role: ParticipantView['role'], questions: { key: string; label: string }[]) {
      TestBed.configureTestingModule({ providers: [provideRouter([])] });
      const fixture = TestBed.createComponent(SignSheetComponent);
      fixture.componentRef.setInput('participant', participant({ role }));
      fixture.componentRef.setInput('questions', questions);
      const sent: SignRequest[] = [];
      fixture.componentInstance.submitted.subscribe((r) => sent.push(r));
      fixture.detectChanges();
      return { fixture, el: fixture.nativeElement as HTMLElement, sent };
    }

    it('no habilita firmar sin identidad, declaraciones, respuestas explícitas y trazo', () => {
      const { fixture, el, sent } = mount('PATIENT', [{ key: 'photos', label: 'Fotografías' }]);
      const sign = () => el.querySelector<HTMLButtonElement>('sn-sticky-actions .sn-btn--gold')!;
      expect(sign().disabled).toBe(true);
      const boxes = el.querySelectorAll<HTMLInputElement>('input[type="checkbox"]');
      expect(boxes.length).toBe(3);
      boxes.forEach((b) => b.click());
      fixture.detectChanges();
      expect(sign().disabled).toBe(true);   // faltan la respuesta y el trazo
      // Ninguna opción viene preseleccionada.
      expect(el.querySelectorAll<HTMLInputElement>('input[type="radio"]:checked').length).toBe(0);
      el.querySelectorAll<HTMLInputElement>('input[type="radio"]')[1].click();   // No autorizo
      fixture.detectChanges();
      (fixture.componentInstance as unknown as { stroke: { set(v: string): void } }).stroke.set('iVBOR');
      fixture.detectChanges();
      expect(sign().disabled).toBe(false);
      sign().click();
      expect(sent).toHaveLength(1);
      expect(sent[0]).toMatchObject({
        identityChecked: true, readComplete: true, acceptedStatements: ['READ_COMPLETE', 'EXPRESS_ACCEPTANCE'],
        decisions: [{ key: 'photos', decision: 'DENY' }],
      });
    });

    it('el profesional no confirma identidad: firma con su sesión', () => {
      const { el } = mount('DENTIST', []);
      expect(el.querySelectorAll('input[type="checkbox"]').length).toBe(2);
      expect(el.textContent).toContain('con tu sesión');
    });

    it('el profesional puede firmar con su sesión sin trazo: la solicitud no lleva identityChecked ni trazo, y conserva las declaraciones', () => {
      const { fixture, el, sent } = mount('ORTHODONTIST', []);
      const sign = () => el.querySelector<HTMLButtonElement>('sn-sticky-actions .sn-btn--gold')!;
      expect(sign().disabled).toBe(true);   // las declaraciones siguen siendo obligatorias
      el.querySelectorAll<HTMLInputElement>('input[type="checkbox"]').forEach((b) => b.click());
      fixture.detectChanges();
      expect(sign().disabled).toBe(false);
      expect(el.textContent).toContain('Firma electrónica autenticada');
      expect(el.textContent).toContain('(opcional)');
      sign().click();
      expect(sent).toHaveLength(1);
      expect(sent[0].identityChecked).toBeUndefined();
      expect(sent[0].strokePng ?? null).toBeNull();
      expect(sent[0].acceptedStatements).toEqual(['READ_COMPLETE', 'EXPRESS_ACCEPTANCE']);
    });

    it('quien no es profesional sigue necesitando identidad y trazo', () => {
      const { fixture, el } = mount('WITNESS', []);
      const sign = () => el.querySelector<HTMLButtonElement>('sn-sticky-actions .sn-btn--gold')!;
      el.querySelectorAll<HTMLInputElement>('input[type="checkbox"]').forEach((b) => b.click());
      fixture.detectChanges();
      expect(sign().disabled).toBe(true);   // falta el trazo
    });
  });

  describe('detalle', () => {
    /** Non-draft documents also request their approval; a legacy one (NOT_REQUIRED) leaves the page as before V22. */
    function flushApproval(doc: PatientDocument, view: ApprovalView = approvalView()) {
      if (doc.status !== 'BORRADOR') {
        http.expectOne('/api/patient-documents/d1/approval').flush(view);
      }
    }

    function open(permissions: string[], doc: PatientDocument, clinical: ClinicalValuesView = NO_CLINICAL) {
      setup(permissions);
      const fixture = TestBed.createComponent(DocumentDetailPage);
      fixture.componentRef.setInput('id', 'p1');
      fixture.componentRef.setInput('docId', 'd1');
      fixture.detectChanges();
      http.expectOne('/api/patient-documents/d1').flush(doc);
      http.expectOne(CLINICAL_URL).flush(clinical);
      flushApproval(doc);
      fixture.detectChanges();
      return { fixture, el: fixture.nativeElement as HTMLElement };
    }

    describe('aprobación profesional (V22)', () => {
      const issued = () =>
        document({ status: 'PENDIENTE_FIRMA', issuedAt: '2026-12-12T10:00:00Z', participants: [participant({ id: 'pt1', role: 'PATIENT' }), participant({ id: 'pt2', role: 'WITNESS', fullName: 'Testigo' })] });
      const checklist = Array.from({ length: 12 }, (_, i) => ({ key: `K${i + 1}`, label: `Confirmación ${i + 1}` }));
      const pending = () =>
        approvalView({
          state: 'PENDING_REVIEW', required: true, message: 'Pendiente de revisión del odontólogo.', canDecide: true,
          checklist, signingEnabled: false,
          automaticChecks: [{ code: 'PDF_OK', label: 'PDF verificable', passed: true, detail: '' }],
        });

      function load(permissions: string[], view: ApprovalView) {
        (URL as unknown as { createObjectURL: () => string }).createObjectURL = () => 'blob:test';
        (URL as unknown as { revokeObjectURL: () => void }).revokeObjectURL = () => undefined;
        setup(permissions);
        const fixture = TestBed.createComponent(DocumentDetailPage);
        fixture.componentRef.setInput('id', 'p1');
        fixture.componentRef.setInput('docId', 'd1');
        fixture.detectChanges();
        http.expectOne('/api/patient-documents/d1').flush(issued());
        http.expectOne(CLINICAL_URL).flush(NO_CLINICAL);
        http.expectOne('/api/patient-documents/d1/approval').flush(view);
        if (view.state !== 'NOT_REQUIRED') {
          // The review viewer only shows the PDF: it must not be recorded as a download.
          http
            .expectOne((r) => r.url === '/api/patient-documents/d1/pdf' && r.params.get('file') === 'issued' && r.params.get('disposition') === 'inline')
            .flush(new Blob(['x']));
        }
        fixture.detectChanges();
        return { fixture, el: fixture.nativeElement as HTMLElement };
      }

      it('pendiente de revisión: muestra la sección, oculta «Firmar» y explica el motivo', () => {
        const { el } = load(['document:read', 'document:issue', 'document:sign'], pending());
        expect(el.textContent).toContain('Revisión y aprobación profesional');
        expect(el.querySelector('[data-testid="signing-blocked"]')!.textContent).toContain('Pendiente de revisión del odontólogo.');
        expect(el.textContent).not.toContain('Firmar en persona');
        expect(el.textContent).not.toContain('Generar enlace de firma');
      });

      it('aprobar envía las 12 confirmaciones a /approval/approve y recarga documento y aprobación', () => {
        const { fixture, el } = load(['document:read', 'document:issue', 'document:sign'], pending());
        el.querySelectorAll<HTMLInputElement>('[data-testid="checklist"] input').forEach((b) => b.click());
        fixture.detectChanges();
        el.querySelector<HTMLButtonElement>('[data-testid="approve"]')!.click();
        const post = http.expectOne('/api/patient-documents/d1/approval/approve');
        expect(post.request.method).toBe('POST');
        expect(Object.keys(post.request.body.checklist).length).toBe(12);
        expect(Object.values(post.request.body.checklist).every((v) => v === true)).toBe(true);
        post.flush({ ...pending(), state: 'APPROVED', signingEnabled: true });
        http.expectOne('/api/patient-documents/d1').flush(issued());
        http.expectOne('/api/patient-documents/d1/approval').flush({ ...pending(), state: 'APPROVED', canDecide: false, signingEnabled: true });
        http.expectOne((r) => r.url === '/api/patient-documents/d1/pdf').flush(new Blob(['x']));
        fixture.detectChanges();
        expect(el.textContent).toContain('Documento aprobado para firma.');
        expect(el.textContent).toContain('Firmar en persona');
        expect(el.textContent).not.toContain('Generar enlace de firma');
        expect(el.querySelector('[data-testid="signing-blocked"]')).toBeNull();
      });

      it('devolver envía el motivo a /approval/return', () => {
        const { fixture, el } = load(['document:read', 'document:issue'], pending());
        el.querySelector<HTMLButtonElement>('[data-testid="return"]')!.click();
        fixture.detectChanges();
        const area = el.querySelector<HTMLTextAreaElement>('#appr-reason')!;
        area.value = 'Falta confirmar el procedimiento.';
        area.dispatchEvent(new Event('input'));
        fixture.detectChanges();
        el.querySelector<HTMLButtonElement>('[data-testid="confirm-return"]')!.click();
        const post = http.expectOne('/api/patient-documents/d1/approval/return');
        expect(post.request.body).toEqual({ reason: 'Falta confirmar el procedimiento.' });
        post.flush(pending());
        http.expectOne('/api/patient-documents/d1').flush(issued());
        http.expectOne('/api/patient-documents/d1/approval').flush({ ...pending(), state: 'REQUIRES_CORRECTION', canDecide: false });
        http.expectOne((r) => r.url === '/api/patient-documents/d1/pdf').flush(new Blob(['x']));
        fixture.detectChanges();
        expect(el.textContent).toContain('Documento devuelto para corrección.');
        expect(el.textContent).toContain('Requiere corrección');
      });

      it('«Consultar historial» pide /approval/history y lo muestra', () => {
        const { fixture, el } = load(['document:read', 'document:issue'], pending());
        el.querySelector<HTMLButtonElement>('[data-testid="show-history"]')!.click();
        http.expectOne('/api/patient-documents/d1/approval/history').flush([
          { id: 1, type: 'DOCUMENT_REVIEW_REQUESTED', outcome: 'SUCCESS', occurredAt: '2026-12-12T10:00:00Z', actorUserId: null, actorName: null, reason: null, checklist: {}, evidence: {} },
        ]);
        fixture.detectChanges();
        expect(el.querySelector('[data-testid="history"]')!.textContent).toContain('Revisión solicitada');
      });

      it('invalidada: muestra lo que cambió y bloquea la firma con el mensaje del backend', () => {
        const { el } = load(['document:read', 'document:issue', 'document:sign'], {
          ...pending(), state: 'INVALIDATED', message: 'La aprobación quedó invalidada: el documento cambió.', integrityOk: false, changed: ['Representantes legales'],
        });
        expect(el.querySelector('[data-testid="changed"]')!.textContent).toContain('Representantes legales');
        expect(el.querySelector('[data-testid="signing-blocked"]')!.textContent).toContain('invalidada');
        expect(el.textContent).not.toContain('Firmar en persona');
      });

      it('un documento anterior a V22 (NOT_REQUIRED) no muestra la sección ni bloquea la firma', () => {
        const { el } = load(['document:read', 'document:sign'], approvalView());
        expect(el.textContent).not.toContain('Revisión y aprobación profesional');
        expect(el.textContent).toContain('Firmar en persona');
        expect(el.textContent).not.toContain('Generar enlace de firma');
      });
    });

    it('un borrador muestra el formulario sin las autorizaciones y bloquea emitir si falta un obligatorio', () => {
      const { el } = open(['document:issue', 'document:read'], document());
      expect(el.querySelector('#f-obs')).not.toBeNull();
      expect(el.querySelector('#f-photos')).toBeNull();
      expect(el.textContent).toContain('las responde quien firma');
      const emit = Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes('Emitir documento'))!;
      expect(emit.disabled).toBe(true);
    });

    it('guarda solo los campos manuales: los del perfil profesional se muestran de solo lectura y no se reenvían', () => {
      const doc = document({
        fieldValues: { obs: '', prof: 'Dra. Sintetica' },
        fields: [
          { key: 'prof', label: 'Odontólogo responsable', type: 'TEXT', required: true, source: 'PROFESSIONAL', options: null },
          { key: 'obs', label: 'Observaciones', type: 'TEXT', required: true, source: 'MANUAL', options: null },
        ],
      });
      const { fixture, el } = open(['document:issue', 'document:read'], doc);
      const prof = el.querySelector<HTMLInputElement>('#f-prof')!;
      expect(prof.readOnly).toBe(true);
      expect(prof.value).toBe('Dra. Sintetica');
      const obs = el.querySelector<HTMLInputElement>('#f-obs')!;
      obs.value = 'Texto sintetico';
      obs.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes('Guardar borrador'))!.click();
      const req = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/patient-documents/d1/fields');
      expect(JSON.stringify(req.request.body)).toContain('Texto sintetico');
      expect(JSON.stringify(req.request.body)).not.toContain('prof');
      expect(JSON.stringify(req.request.body)).not.toContain('Sintetica');
      req.flush(doc);
    });

    it('un documento abierto ofrece firmar solo con document:sign', () => {
      const open1 = open(['document:read'], document({ status: 'PENDIENTE_FIRMA' }));
      expect(open1.el.textContent).not.toContain('Firmar en persona');
      http.verify();
      TestBed.resetTestingModule();
      const open2 = open(['document:read', 'document:sign'], document({ status: 'PENDIENTE_FIRMA' }));
      expect(open2.el.textContent).toContain('Firmar en persona');
      expect(open2.el.textContent).not.toContain('Generar enlace de firma');
    });

    it('la firma remota no está disponible: el personal no puede pedir ni ver enlaces o códigos, y se le explica la alternativa', () => {
      const { el } = open(['document:read', 'document:issue', 'document:sign'], document({ status: 'PENDIENTE_FIRMA' }));
      expect(el.querySelector('[data-testid="remote-unavailable"]')!.textContent).toContain('La firma remota no está disponible');
      const labels = Array.from(el.querySelectorAll('button')).map((b) => b.textContent ?? '');
      expect(labels.filter((l) => /enlace|código/i.test(l))).toEqual([]);
      http.expectNone((r) => r.url.includes('signing-link'));
    });

    it('sin document:sign o con el documento en borrador no se menciona la firma remota', () => {
      const reader = open(['document:read'], document({ status: 'PENDIENTE_FIRMA' }));
      expect(reader.el.querySelector('[data-testid="remote-unavailable"]')).toBeNull();
      http.verify();
      TestBed.resetTestingModule();
      const draft = open(['document:read', 'document:issue', 'document:sign'], document({ status: 'BORRADOR' }));
      expect(draft.el.querySelector('[data-testid="remote-unavailable"]')).toBeNull();
    });

    it('un documento firmado no ofrece editar ni firmar; permite descargar, verificar y revocar autorizaciones', () => {
      const signed = document({
        status: 'FIRMADO', finalPdfSha256: 'a'.repeat(64), unsignedPdfSha256: 'b'.repeat(64),
        participants: [participant({ status: 'SIGNED' })],
        decisions: [{ id: 'x1', participantId: 'pt1', key: 'photos', decision: 'AUTHORIZE', decidedAt: '2026-12-12T11:00:00Z', replacesId: null, inForce: true }],
      });
      const { fixture, el } = open(['document:read', 'document:sign', 'document:annul'], signed);
      expect(el.querySelector('#f-obs')).toBeNull();
      expect(el.textContent).not.toContain('Firmar en persona');
      expect(el.textContent).toContain('Descargar PDF firmado');
      expect(el.textContent).toContain('Revocar autorización');
      expect(el.textContent).toContain('Fotografías');
      Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes('Verificar integridad'))!.click();
      http.expectOne('/api/patient-documents/d1/verify').flush({
        documentId: 'd1', status: 'FIRMADO', templateVersionId: 'v', versionNo: 1, templateOriginalSha256: 'a', templateContentSha256: 'b',
        issuedPdf: null, finalPdf: null, evidence: [], valid: false, problems: ['FINAL_PDF_BYTES_ALTERED_OR_MISSING'], checkedAt: '2026-12-12T12:00:00Z',
      });
      http.expectOne('/api/patient-documents/d1').flush(signed);
      flushApproval(signed);
      fixture.detectChanges();
      expect(el.textContent).toContain('Se encontraron problemas de integridad');
      expect(el.textContent).toContain('El PDF firmado fue alterado');
    });

    it('la copia diligenciada solo se ofrece con filledCopySha256', () => {
      const none = open(['document:read', 'document:sign'], document({ status: 'FIRMADO', finalPdfSha256: 'a'.repeat(64) }));
      expect(none.el.textContent).not.toContain('Descargar copia diligenciada');
    });

    it('la copia diligenciada se descarga con ?file=filled y la verificación explica su fallo', () => {
      const filled = document({ status: 'FIRMADO', finalPdfSha256: 'a'.repeat(64), filledCopySha256: 'c'.repeat(64) });
      const { fixture, el } = open(['document:read', 'document:sign'], filled);
      expect(el.textContent).toContain('Copia diligenciada · SHA-256 cccccccccccc…');
      const btn = (t: string) => Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes(t))!;
      btn('Descargar copia diligenciada').click();
      http.expectOne((r) => r.url === '/api/patient-documents/d1/pdf' && r.params.get('file') === 'filled').flush(new Blob(['x']));

      btn('Verificar integridad').click();
      http.expectOne('/api/patient-documents/d1/verify').flush({
        documentId: 'd1', status: 'FIRMADO', templateVersionId: 'v', versionNo: 1, templateOriginalSha256: 'a', templateContentSha256: 'b',
        issuedPdf: null, finalPdf: null, evidence: [], valid: false, problems: ['FILLED_COPY_NOT_THE_ISSUED_PDF'], checkedAt: '2026-12-12T12:00:00Z',
        filledCopy: { kind: 'FILLED_COPY', documentSha256: 'c', registrySha256: 'c', actualStatus: 'OK', valid: false },
      });
      http.expectOne('/api/patient-documents/d1').flush(filled);
      flushApproval(filled);
      fixture.detectChanges();
      expect(el.textContent).toContain('La copia diligenciada no es el mismo PDF que se emitió.');
      expect(el.textContent).toContain('no coincide con lo registrado');
    });

    it('con las firmas obligatorias completas, el participante opcional sin firmar figura «No requerida»', () => {
      const d = document({
        status: 'PARCIALMENTE_FIRMADO',
        participants: [
          participant({ id: 'a', role: 'PATIENT', required: false, status: 'PENDING' }),
          participant({ id: 'b', role: 'LEGAL_REPRESENTATIVE', required: true, status: 'SIGNED' }),
        ],
      });
      const { el } = open(['document:read'], d);
      expect(el.textContent).toContain('No requerida');
      expect(el.textContent).not.toContain('Pendiente');
    });

    it('si falta una firma obligatoria el testigo opcional sigue «Pendiente»', () => {
      const d = document({
        status: 'PENDIENTE_FIRMA',
        participants: [
          participant({ id: 'a', role: 'PATIENT', required: true, status: 'PENDING' }),
          participant({ id: 'w', role: 'WITNESS', required: false, status: 'PENDING' }),
        ],
      });
      const { el } = open(['document:read'], d);
      expect(el.textContent).not.toContain('No requerida');
    });

    it('menor: el espacio del paciente figura «No requerida» desde el inicio y no ofrece acciones de firma', () => {
      const d = document({
        status: 'PENDIENTE_FIRMA',
        participants: [
          participant({ id: 'a', role: 'PATIENT', required: false, status: 'PENDING' }),
          participant({ id: 'b', role: 'LEGAL_REPRESENTATIVE', required: true, status: 'PENDING' }),
        ],
      });
      const { el } = open(['document:read', 'document:sign'], d);
      const items = Array.from(el.querySelectorAll<HTMLElement>('.parts li'));
      const child = items.find((li) => li.textContent?.includes('Paciente:'))!;
      const rep = items.find((li) => li.textContent?.includes('Representante legal:'))!;
      expect(child.textContent).toContain('No requerida');
      expect(child.querySelectorAll('button').length).toBe(0);
      expect(rep.textContent).toContain('Pendiente');
      expect(Array.from(rep.querySelectorAll('button')).some((b) => b.textContent?.includes('Firmar en persona'))).toBe(true);
    });

    it('un adulto sin representante conserva sus acciones de firma', () => {
      const d = document({ status: 'PENDIENTE_FIRMA', participants: [participant({ id: 'a', role: 'PATIENT', required: true, status: 'PENDING' })] });
      const { el } = open(['document:read', 'document:sign'], d);
      expect(Array.from(el.querySelectorAll('button')).some((b) => b.textContent?.includes('Firmar en persona'))).toBe(true);
    });

    describe('vigencia del representante legal', () => {
      const withRep = (status: ParticipantView['status'], rep: RepresentationView, docStatus: PatientDocument['status']) =>
        document({
          status: docStatus,
          fieldValues: { obs: 'ok' },
          participants: [participant({ id: 'b', role: 'LEGAL_REPRESENTATIVE', required: true, status, representation: rep })],
        });
      const btn = (el: HTMLElement, text: string) =>
        Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes(text));

      it('muestra la insignia y las fechas del estado vigente', () => {
        const { el } = open(['document:read', 'document:sign'], withRep('PENDING', representation({}), 'PENDIENTE_FIRMA'));
        const box = el.querySelector('[data-testid="representation"]')!;
        expect(box.textContent).toContain('Representación vigente');
        expect(box.textContent).toContain('Vigente desde 01/01/2026 hasta 01/01/2027');
        expect(el.querySelector('[data-testid="representation-alert"]')).toBeNull();
        expect(btn(el, 'Firmar en persona')!.disabled).toBe(false);
      });

      it('sin fecha de fin lo indica', () => {
        const { el } = open(['document:read'], withRep('PENDING', representation({ validUntil: null, openEnded: true }), 'PENDIENTE_FIRMA'));
        expect(el.querySelector('[data-testid="representation"]')!.textContent).toContain('sin fecha de fin');
      });

      const cases: [RepresentationView['state'], string][] = [
        ['VENCIDA', 'Representación vencida'],
        ['NO_VIGENTE_AUN', 'Representación aún no vigente'],
        ['INACTIVA', 'Representación inactiva'],
      ];
      for (const [state, label] of cases) {
        it(`estado ${state}: insignia con texto, aviso del backend y firma deshabilitada`, () => {
          const msg = 'Mensaje del backend sintetico para ' + state;
          const { el } = open(['document:read', 'document:sign'], withRep('PENDING', representation({ state, valid: false, message: msg }), 'PENDIENTE_FIRMA'));
          expect(el.querySelector('[data-testid="representation"]')!.textContent).toContain(label);
          const alert = el.querySelector('[data-testid="representation-alert"]')!;
          expect(alert.getAttribute('role')).toBe('alert');
          expect(alert.textContent).toContain(msg);
          expect(btn(el, 'Firmar en persona')!.disabled).toBe(true);
        });
      }

      it('en borrador con representación no válida deshabilita Emitir y explica por qué', () => {
        const { el } = open(['document:read', 'document:issue'], withRep('PENDING', representation({ state: 'VENCIDA', valid: false, message: 'Venció.' }), 'BORRADOR'));
        expect(el.querySelector('[data-testid="issue-blocked"]')!.textContent).toContain('No se puede emitir: la representación legal no está vigente.');
        expect(btn(el, 'Emitir documento')!.disabled).toBe(true);
      });

      it('en borrador con representación vigente permite emitir', () => {
        const { el } = open(['document:read', 'document:issue'], withRep('PENDING', representation({}), 'BORRADOR'));
        expect(el.querySelector('[data-testid="issue-blocked"]')).toBeNull();
        expect(btn(el, 'Emitir documento')!.disabled).toBe(false);
      });

      it('firmado: muestra la evidencia guardada al firmar', () => {
        const { el } = open(['document:read'], withRep('SIGNED', representation({ atSigning: true, evaluatedOn: '2026-12-10' }), 'FIRMADO'));
        const box = el.querySelector('[data-testid="representation"]')!;
        expect(box.textContent).toContain('Firmó con representación vigente (evaluada el 10/12/2026).');
        expect(el.querySelector('[data-testid="representation-alert"]')).toBeNull();
      });

      it('el 422 del backend al emitir llega al usuario con su texto', () => {
        const { fixture, el } = open(['document:read', 'document:issue'], withRep('PENDING', representation({}), 'BORRADOR'));
        btn(el, 'Emitir documento')!.click();
        fixture.detectChanges();
        Array.from(el.querySelectorAll<HTMLButtonElement>('sn-sheet button')).find((b) => b.textContent?.trim() === 'Emitir')!.click();
        http.expectOne((r) => r.method === 'POST' && r.url.includes('/issue')).flush(
          { detail: 'La representación legal venció el 14/06/2026; actualice su vigencia o registre otro representante.' },
          { status: 422, statusText: 'Unprocessable' },
        );
        fixture.detectChanges();
        expect(el.querySelector('.sn-alert[role="alert"]')!.textContent).toContain('La representación legal venció el 14/06/2026');
      });
    });

    it('anular exige motivo antes de habilitar el botón', () => {
      const { fixture, el } = open(['document:read', 'document:annul'], document({ status: 'PENDIENTE_FIRMA' }));
      Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes('Anular documento'))!.click();
      fixture.detectChanges();
      const confirm = () => Array.from(el.querySelectorAll<HTMLButtonElement>('sn-sheet button')).find((b) => b.textContent?.trim() === 'Anular')!;
      expect(confirm().disabled).toBe(true);
      const area = el.querySelector<HTMLTextAreaElement>('#reason')!;
      area.value = 'Error de captura sintetico';
      area.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      expect(confirm().disabled).toBe(false);
    });

    describe('datos clínicos de ortodoncia (V20)', () => {
      const btn = (el: HTMLElement, text: string) =>
        Array.from(el.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes(text));
      const item = (fieldKey: string, label: string, text: string) => ({
        fieldKey, label, versionNo: 2, valueKind: 'VALUE' as const, displayText: text,
        confirmedByName: 'Dra. Sintetica', confirmedAt: '2026-12-15T15:30:00Z',
      });
      const pendingView = (): ClinicalValuesView => ({
        applies: true,
        ready: false,
        missing: [{ fieldKey: 'molar_class', label: 'Clase molar', reason: 'ENTERED' }, { fieldKey: 'involved_teeth', label: 'Dientes comprometidos', reason: 'EMPTY' }],
        values: [item('orthodontic_diagnosis', 'Diagnóstico ortodóncico', 'Texto sintetico de diagnóstico')],
        snapshot: null,
      });

      it('applies=false no muestra el bloque', () => {
        const { el } = open(['document:read'], document({ status: 'BORRADOR' }));
        expect(el.querySelector('[data-testid="clinical-values"]')).toBeNull();
        expect(el.textContent).not.toContain('Datos clínicos de ortodoncia');
      });

      it('si la consulta falla, el bloque no se muestra y el resto de la página sigue', () => {
        setup(['document:read']);
        const fixture = TestBed.createComponent(DocumentDetailPage);
        fixture.componentRef.setInput('id', 'p1');
        fixture.componentRef.setInput('docId', 'd1');
        fixture.detectChanges();
        http.expectOne('/api/patient-documents/d1').flush(document({ status: 'BORRADOR' }));
        http.expectOne(CLINICAL_URL).flush({ detail: 'x' }, { status: 500, statusText: 'Error' });
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="clinical-values"]')).toBeNull();
        expect(fixture.nativeElement.textContent).toContain('Resumen');
      });

      it('applies=true separa confirmados (versión, quién, cuándo) de pendientes y enlaza a la historia', () => {
        const { el } = open(['document:read', 'document:issue'], document({ status: 'BORRADOR' }), pendingView());
        const block = el.querySelector('[data-testid="clinical-values"]')!;
        expect(block.textContent).toContain('Datos clínicos de ortodoncia');
        const confirmed = block.querySelector('[data-testid="clinical-confirmed"]')!;
        expect(confirmed.textContent).toContain('Diagnóstico ortodóncico');
        expect(confirmed.textContent).toContain('Versión 2');
        expect(confirmed.textContent).toContain('Dra. Sintetica');
        const missing = block.querySelector('[data-testid="clinical-missing"]')!;
        expect(missing.textContent).toContain('Clase molar');
        expect(missing.textContent).toContain('Sin confirmar');
        expect(missing.textContent).toContain('Dientes comprometidos');
        expect(missing.textContent).toContain('Sin dato');
        expect(confirmed.textContent).not.toContain('Clase molar');
        expect(block.querySelector('a')!.getAttribute('href')).toBe('/pacientes/p1/historia?seccion=ortodoncia');
        expect(el.textContent).not.toContain('Sonrisa');
      });

      it('con snapshot muestra «Valores congelados al emitir» con huella corta y completa en title', () => {
        const sha = 'ab'.repeat(32);
        const view: ClinicalValuesView = {
          applies: true, ready: true, missing: [], values: [],
          snapshot: { frozenAt: '2026-12-15T16:00:00Z', snapshotSha256: sha, entries: [{ ...item('molar_class', 'Clase molar', 'No aplica'), printedJustification: 'Breve' }] },
        };
        const { el } = open(['document:read'], document({ status: 'PENDIENTE_FIRMA' }), view);
        const frozen = el.querySelector('[data-testid="clinical-frozen"]')!;
        expect(frozen.textContent).toContain('Valores congelados al emitir');
        expect(frozen.querySelector('code')!.getAttribute('title')).toBe(sha);
        expect(frozen.querySelector('code')!.textContent).not.toContain(sha);
        expect(el.querySelector('[data-testid="clinical-values"]')!.textContent).toContain('Clase molar');
        expect(el.querySelector('[data-testid="clinical-missing"]')).toBeNull();
      });

      it('el 422 de emisión por datos pendientes se muestra con la lista y se vuelve a consultar el bloque', () => {
        const { fixture, el } = open(['document:read', 'document:issue'], document({ status: 'BORRADOR', fieldValues: { obs: 'Texto sintetico' } }), pendingView());
        btn(el, 'Emitir documento')!.click();
        fixture.detectChanges();
        Array.from(el.querySelectorAll<HTMLButtonElement>('sn-sheet button')).find((b) => b.textContent?.trim() === 'Emitir')!.click();
        http.expectOne((r) => r.method === 'POST' && r.url.includes('/issue')).flush(
          { detail: 'Faltan datos clínicos de ortodoncia por confirmar: Clase molar, Dientes comprometidos.' },
          { status: 422, statusText: 'Unprocessable' },
        );
        http.expectOne(CLINICAL_URL).flush(pendingView());
        fixture.detectChanges();
        expect(el.querySelector('.sn-alert[role="alert"]')!.textContent).toContain('Faltan datos clínicos de ortodoncia por confirmar: Clase molar, Dientes comprometidos.');
      });
    });
  });
});
