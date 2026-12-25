import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { signInWith } from '../../core/auth/testing';
import { PatientFormPage } from './patient-form.page';

const MATCH = {
  patient: {
    id: 'p9', firstName: 'Existente', lastName: 'Prueba', documentType: 'CC', documentNumber: '123',
    phone: null, birthDate: '2000-01-31', age: 26, minor: false, needsRepresentative: false, status: 'ACTIVE',
  },
  reason: 'DOCUMENT',
};

describe('PatientFormPage', () => {
  let http: HttpTestingController;
  let router: Router;

  async function setup(id?: string) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    signInWith(['patient:read', 'patient:write']);
    const fixture = TestBed.createComponent(PatientFormPage);
    if (id) {
      fixture.componentRef.setInput('id', id);
    }
    fixture.detectChanges();
    http.expectOne('/api/patients/document-types').flush([{ code: 'CC', name: 'Cédula de ciudadanía' }]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const set = (sel: string, value: string, evt = 'input') => {
      const c = el.querySelector<HTMLInputElement | HTMLSelectElement>(sel)!;
      c.value = value;
      c.dispatchEvent(new Event(evt));
    };
    const fillValid = () => {
      set('#p-doctype', 'CC', 'change');
      set('#p-docnum', '123');
      set('#p-first', 'Paciente');
      set('#p-last', 'Prueba');
      set('#p-birth', '2000-01-31');
      set('#p-phone', '3000000000');
    };
    const submit = () => {
      el.querySelector('form')!.dispatchEvent(new Event('submit'));
      fixture.detectChanges();
    };
    return { fixture, el, set, fillValid, submit };
  }

  afterEach(() => http.verify());

  it('valida campos obligatorios y contacto sin llamar a la API', async () => {
    const { el, submit } = await setup();
    submit();
    for (const text of ['Selecciona el tipo de documento.', 'Escribe el número de documento.', 'Escribe los nombres.', 'Escribe los apellidos.', 'Indica la fecha de nacimiento.']) {
      expect(el.textContent).toContain(text);
    }
    expect(el.textContent).toContain('Falta un teléfono o un correo');
    http.expectNone((r) => r.url.startsWith('/api/patients'));
  });

  it('sin coincidencias crea el paciente y navega a su ficha', async () => {
    const { fillValid, submit } = await setup();
    const nav = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fillValid();
    submit();
    const dup = http.expectOne((r) => r.url === '/api/patients/duplicates');
    expect(dup.request.params.get('documentNumber')).toBe('123');
    dup.flush({ matches: [] });
    const post = http.expectOne('/api/patients');
    expect(post.request.method).toBe('POST');
    expect(post.request.body.duplicateJustification).toBeUndefined();
    post.flush({ id: 'nuevo' });
    expect(nav).toHaveBeenCalledWith(['/pacientes', 'nuevo'], { info: { patientSaved: 'created' } });
  });

  it('con coincidencias las muestra, exige justificación y la envía', async () => {
    const { el, fixture, fillValid, submit, set } = await setup();
    const nav = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fillValid();
    submit();
    http.expectOne((r) => r.url === '/api/patients/duplicates').flush({ matches: [MATCH] });
    fixture.detectChanges();
    expect(el.querySelector('#dup-title')?.textContent).toContain('duplicado');
    expect(el.textContent).toContain('Existente Prueba');
    expect(el.textContent).toContain('Mismo tipo y número de documento');
    http.expectNone('/api/patients');

    set('#p-justification', 'corta');
    submit();
    expect(el.textContent).toContain('al menos 10 caracteres');
    http.expectNone('/api/patients');

    set('#p-justification', 'Homónimo confirmado con el paciente');
    submit();
    const post = http.expectOne('/api/patients');
    expect(post.request.body.duplicateJustification).toBe('Homónimo confirmado con el paciente');
    post.flush({ id: 'nuevo' });
    expect(nav).toHaveBeenCalled();
  });

  it('cambiar el documento descarta las coincidencias mostradas', async () => {
    const { el, fixture, fillValid, submit, set } = await setup();
    fillValid();
    submit();
    http.expectOne((r) => r.url === '/api/patients/duplicates').flush({ matches: [MATCH] });
    fixture.detectChanges();
    set('#p-docnum', '999');
    fixture.detectChanges();
    expect(el.querySelector('#dup-title')).toBeNull();
  });

  it('muestra el error del servidor al guardar', async () => {
    const { el, fillValid, submit, fixture } = await setup();
    fillValid();
    submit();
    http.expectOne((r) => r.url === '/api/patients/duplicates').flush({ matches: [] });
    http.expectOne('/api/patients').flush({ detail: 'Ya existe un paciente con ese documento.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Ya existe un paciente');
  });

  it('en edición precarga los datos y hace PUT sin consultar duplicados', async () => {
    const { el, fixture, submit } = await setup('p1');
    http.expectOne('/api/patients/p1').flush({
      id: 'p1', documentType: 'CC', documentNumber: '123', firstName: 'Paciente', lastName: 'Prueba',
      birthDate: '2000-01-31', sex: null, phone: '3000000000', secondaryPhone: null, email: null, address: null, city: null,
    });
    fixture.detectChanges();
    expect(el.querySelector<HTMLInputElement>('#p-first')!.value).toBe('Paciente');
    const nav = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    submit();
    http.expectNone((r) => r.url === '/api/patients/duplicates');
    const put = http.expectOne('/api/patients/p1');
    expect(put.request.method).toBe('PUT');
    expect(nav).not.toHaveBeenCalled(); // la confirmación espera la respuesta del servidor
    put.flush({ id: 'p1' });
    expect(nav).toHaveBeenCalledWith(['/pacientes', 'p1'], { info: { patientSaved: 'updated' } });
  });

  const alertText = (el: HTMLElement) => el.querySelector('.summary')?.textContent ?? '';
  const settle = () => new Promise((resolve) => setTimeout(resolve));
  const primary = (el: HTMLElement) => el.querySelector<HTMLButtonElement>('sn-sticky-actions button')!;
  const PATIENT = {
    id: 'p1', documentType: 'CC', documentNumber: '000123', firstName: 'Paciente', lastName: 'Prueba',
    birthDate: '2000-01-31', sex: null, phone: '3000000000', secondaryPhone: null, email: null, address: null, city: null,
  };
  async function edit() {
    const ctx = await setup('p1');
    http.expectOne('/api/patients/p1').flush(PATIENT);
    ctx.fixture.detectChanges();
    return ctx;
  }

  it('el alta empieza vacía, con su propósito, los opcionales marcados y sin errores', async () => {
    const { el } = await setup();
    expect(el.querySelector('h1')!.textContent).toBe('Nuevo paciente');
    expect(el.textContent).toContain('Registra sus datos de identificación y contacto.');
    expect(Array.from(el.querySelectorAll('#p-doctype option')).map((o) => o.textContent)).toEqual(['Selecciona…', 'Cédula de ciudadanía']);
    expect(Array.from(el.querySelectorAll('label:has(.opt)')).map((l) => l.getAttribute('for'))).toEqual(['p-sex', 'p-phone2', 'p-address', 'p-city']);
    expect(el.querySelector('.sn-error, .summary')).toBeNull();
    expect(primary(el).textContent!.trim()).toBe('Crear paciente');
  });

  // Mismos casos que Fields.java: ni más estricto ni más permisivo que el servidor.
  it.each([
    ['3000000', true], ['+57 300 123-4567', true], ['601 (555) 1234', true], ['1'.repeat(30), true], ['+' + '1'.repeat(30), true], ['  3000000  ', true],
    ['300000', false], ['1'.repeat(31), false], ['(601) 5551234', false], ['3000000-', false], ['abc', false], ['300 000 ext 5', false], ['30+0000000', false],
  ])('teléfono «%s»: válido %s', async (value, valid) => {
    const { el, fixture, fillValid, set, submit } = await setup();
    fillValid();
    set('#p-phone', value);
    submit();
    if (valid) {
      http.expectOne((r) => r.url === '/api/patients/duplicates').flush({ matches: [] });
      expect(http.expectOne('/api/patients').request.body.phone).toBe(value.trim());
    } else {
      fixture.detectChanges();
      expect(el.querySelector('#p-phone')!.getAttribute('aria-describedby')).toBe('p-phone-error');
      expect(el.querySelector('#p-phone-error')!.textContent).toContain('Teléfono:');
      expect(alertText(el)).toContain('Revisa 1 campo');
    }
  });

  it.each([
    ['000123', true], ['AB-12.3 4', true], ['A'.repeat(30), true],
    ['-123', false], ['12#4', false], ['Ñ123', false], ['A'.repeat(31), false],
  ])('documento «%s»: válido %s', async (value, valid) => {
    const { el, fillValid, set, submit } = await setup();
    fillValid();
    set('#p-docnum', value);
    submit();
    if (valid) {
      http.expectOne((r) => r.url === '/api/patients/duplicates');
    } else {
      expect(el.querySelector('#p-docnum-error')).not.toBeNull();
      expect(alertText(el)).toContain('Revisa 1 campo');
    }
  });

  it('avisa del formato al salir del campo, sin esperar a guardar', async () => {
    const { el, fixture, set } = await setup();
    set('#p-phone', 'abc');
    el.querySelector('#p-phone')!.dispatchEvent(new Event('blur'));
    fixture.detectChanges();
    expect(el.querySelector('#p-phone-error')!.textContent).toContain('solo números');
    expect(el.querySelector('.summary')).toBeNull();
  });

  it('el resumen recibe el foco, lleva a cada campo y se actualiza al corregir', async () => {
    const { el, fixture, submit, set } = await setup();
    document.body.append(fixture.nativeElement);
    const scrolled = vi.fn();
    Element.prototype.scrollIntoView = scrolled;
    try {
      submit();
      await settle();
      expect(alertText(el)).toContain('Revisa 6 campos');
      expect(document.activeElement).toBe(el.querySelector('.summary'));
      expect(scrolled).toHaveBeenCalled();
      Array.from(el.querySelectorAll<HTMLButtonElement>('.jump')).find((b) => b.textContent!.includes('apellidos'))!.click();
      fixture.detectChanges();
      await settle();
      expect(document.activeElement!.id).toBe('p-last');
      expect(scrolled).toHaveBeenLastCalledWith({ block: 'center' });
      set('#p-last', 'Prueba');
      fixture.detectChanges();
      expect(alertText(el)).toContain('Revisa 5 campos');
    } finally {
      delete (Element.prototype as Partial<Element>).scrollIntoView;
      fixture.nativeElement.remove();
    }
  });

  it('coloca en su campo los errores del servidor, conserva lo escrito y permite corregir', async () => {
    const { el, fixture, fillValid, submit, set } = await setup();
    fillValid();
    submit();
    http.expectOne((r) => r.url === '/api/patients/duplicates').flush({ matches: [] });
    http.expectOne('/api/patients').flush(
      { detail: 'Hay datos inválidos en la solicitud.', errors: ['phone: El teléfono no es válido.', 'city: La ciudad: no se admite.', 'raro: Otro problema.'] },
      { status: 400, statusText: 'Bad Request' },
    );
    fixture.detectChanges();
    expect(el.querySelector('#p-phone-error')!.textContent).toBe('El teléfono no es válido.');
    expect(el.querySelector('#p-city-error')!.textContent).toBe('La ciudad: no se admite.');
    expect(alertText(el)).toContain('Otro problema.');
    expect(alertText(el)).not.toContain('Hay datos inválidos');
    expect(el.querySelector<HTMLInputElement>('#p-first')!.value).toBe('Paciente');
    set('#p-phone', '3000000001');
    set('#p-city', '');
    submit();
    http.expectOne((r) => r.url === '/api/patients/duplicates');
  });

  it('no envía dos veces mientras consulta o guarda', async () => {
    const { el, fixture, fillValid, submit } = await setup();
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fillValid();
    submit();
    submit();
    expect(primary(el).disabled).toBe(true);
    http.expectOne((r) => r.url === '/api/patients/duplicates').flush({ matches: [] });
    fixture.detectChanges();
    submit();
    http.expectOne('/api/patients').flush({ id: 'nuevo' });
  });

  it('el duplicado se explica sin datos de más, y continuar es una acción aparte del botón principal', async () => {
    const { el, fixture, fillValid, submit, set } = await setup();
    document.body.append(fixture.nativeElement);
    fillValid();
    submit();
    const match = { ...MATCH, patient: { ...MATCH.patient, documentNumber: '9876543210' }, reason: 'NAME_BIRTHDATE' };
    http.expectOne((r) => r.url === '/api/patients/duplicates').flush({ matches: [match] });
    fixture.detectChanges();
    await settle();
    const notice = el.querySelector<HTMLElement>('.duplicate')!;
    expect(document.activeElement).toBe(notice);
    expect(notice.textContent).toContain('Mismos nombres, apellidos y fecha de nacimiento');
    expect(notice.textContent).toContain('CC terminado en 210');
    expect(notice.textContent).not.toContain('9876543210');
    expect(notice.textContent).not.toContain('31/01/2000');
    expect(notice.querySelector('a')!.target).toBe('_blank');
    expect(el.querySelector('sn-sticky-actions')!.textContent).not.toContain('Crear');
    expect(notice.querySelector('button[type="submit"]')!.textContent).toContain('Crear de todos modos');
    set('#p-justification', 'Son hermanos\ncon documentos distintos');
    submit();
    expect(http.expectOne('/api/patients').request.body.duplicateJustification).toBe('Son hermanos con documentos distintos');
    fixture.nativeElement.remove();
  });

  it('si el servidor rechaza el documento por repetido al editar, permite justificarlo', async () => {
    const { el, fixture, set, submit } = await edit();
    set('#p-docnum', '000999');
    submit();
    http.expectOne('/api/patients/p1').flush({ detail: 'Ya existe un paciente con ese documento.' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('.duplicate')!.textContent).toContain('Guardar de todos modos');
    set('#p-justification', 'Documento compartido por error');
    submit();
    const put = http.expectOne('/api/patients/p1');
    expect(put.request.body).toMatchObject({ documentNumber: '000999', duplicateJustification: 'Documento compartido por error' });
  });

  it('la edición identifica al paciente por su nombre guardado, sin mostrar el documento en el encabezado', async () => {
    const { el, fixture, set } = await edit();
    const head = el.querySelector('.sn-page-head')!;
    expect(head.textContent).toContain('Editar paciente');
    set('#p-first', 'Otro');
    fixture.detectChanges();
    expect(head.textContent).toContain('Paciente Prueba');
    expect(head.textContent).not.toContain('000123');
    expect(primary(el).textContent!.trim()).toBe('Guardar cambios');
  });

  it('la edición valida lo cambiado y, si el servidor falla, conserva los datos', async () => {
    const { el, fixture, set, submit } = await edit();
    set('#p-last', '   ');
    submit();
    expect(alertText(el)).toContain('Escribe los apellidos.');
    http.expectNone('/api/patients/p1');
    set('#p-last', 'Corregido');
    submit();
    http.expectOne('/api/patients/p1').flush(null, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(alertText(el)).toContain('Ocurrió un error en el servidor');
    expect(el.querySelector<HTMLInputElement>('#p-last')!.value).toBe('Corregido');
    submit();
    expect(http.expectOne('/api/patients/p1').request.body).toMatchObject({ lastName: 'Corregido', documentNumber: '000123', phone: '3000000000' });
  });

  it('la fecha de nacimiento sigue los límites del servidor', async () => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-24T02:00:00Z') }); // en Bogotá todavía es 23
    try {
      const { el, fixture, fillValid, set, submit } = await setup();
      fillValid();
      for (const [value, error] of [['2026-12-24', 'futura'], ['1905-12-23', 'no puede superar'], ['1905-12-24', null], ['2026-12-23', null]]) {
        set('#p-birth', value!);
        el.querySelector('#p-birth')!.dispatchEvent(new Event('blur'));
        fixture.detectChanges();
        const shown = el.querySelector('#p-birth-error')?.textContent ?? null;
        expect(error ? shown : shown === null).toEqual(error ? expect.stringContaining(error) : true);
      }
      submit();
      http.expectOne((r) => r.url === '/api/patients/duplicates');
    } finally {
      vi.useRealTimers();
    }
  });

  it('si no cargan los tipos de documento, permite reintentar', async () => {
    const { el, fixture } = await setup();
    fixture.componentInstance['loadDocumentTypes']();
    http.expectOne('/api/patients/document-types').flush(null, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.retry')!.click();
    http.expectOne('/api/patients/document-types').flush([]);
    fixture.detectChanges();
    expect(el.querySelector('.retry')).toBeNull();
  });
});
