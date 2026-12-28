import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ConsentNoticeComponent } from './consent-notice.component';

const URL = '/api/patients/p1/encounters/e1/consent-status';

describe('ConsentNoticeComponent', () => {
  function setup(closing = false) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(ConsentNoticeComponent);
    fixture.componentRef.setInput('patientId', 'p1');
    fixture.componentRef.setInput('encounterId', 'e1');
    fixture.componentRef.setInput('closing', closing);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    return { fixture, el, http };
  }

  it('avisa consentimientos pendientes, servicios sin formato y procedimientos sin servicio, sin bloquear', () => {
    const { fixture, el, http } = setup(true);
    http.expectOne(URL).flush({
      services: [
        { serviceId: 's1', serviceName: 'Ortodoncia', state: 'PENDING', missing: ['Consentimiento de ortodoncia'] },
        { serviceId: 's2', serviceName: 'Resinas', state: 'NO_FORMAT', missing: [] },
        { serviceId: 's3', serviceName: 'Limpiezas', state: 'SIGNED', missing: [] },
      ],
      unlinkedProcedures: true,
    });
    fixture.detectChanges();
    const text = el.textContent!;
    expect(text).toContain('Falta el consentimiento firmado de Ortodoncia: Consentimiento de ortodoncia.');
    expect(text).toContain('Resinas no tiene un formato de consentimiento configurado.');
    expect(text).toContain('Hay procedimientos sin un servicio asociado');
    expect(text).not.toContain('Limpiezas');
    expect(text).toContain('Puedes cerrar la atención de todas formas.');
    http.verify();
  });

  it('no muestra nada cuando no hay nada que avisar', () => {
    const { fixture, el, http } = setup();
    http.expectOne(URL).flush({ services: [], unlinkedProcedures: false });
    fixture.detectChanges();
    expect(el.textContent?.trim()).toBe('');
    http.verify();
  });

  it('si la comprobación falla lo dice, en lugar de dar a entender que está todo firmado', () => {
    const { fixture, el, http } = setup();
    http.expectOne(URL).flush({}, { status: 500, statusText: 'Error' });
    fixture.detectChanges();
    expect(el.textContent).toContain('No se pudo comprobar el consentimiento');
    http.verify();
  });
});
