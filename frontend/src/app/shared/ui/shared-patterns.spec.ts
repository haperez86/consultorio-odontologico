import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { fakeAppointment } from '../../features/agenda/testing';
import { appointmentRow } from '../../features/agenda/appointment-row';
import { AppointmentRowComponent } from './appointment-row.component';
import { FilterBarComponent } from './filter-bar.component';
import { NoticeComponent } from './notice.component';
import { StateMessageComponent } from './state-message.component';
import { TabsComponent } from './tabs.component';

@Component({
  imports: [FilterBarComponent],
  template: `
    <sn-filter-bar [live]="true" [activeCount]="value() ? 1 : 0">
      <input id="search" />
      <ng-template #filters><input id="filter" [value]="value()" (input)="value.set($any($event.target).value)" /></ng-template>
    </sn-filter-bar>
  `,
})
class FilterHost {
  readonly value = signal('');
}

@Component({
  imports: [TabsComponent],
  template: `<sn-tabs label="Secciones" [tabs]="tabs" [active]="active()" (activeChange)="active.set($event)" />`,
})
class TabsHost {
  readonly tabs = [{ id: 'a', label: 'Uno' }, { id: 'b', label: 'Dos' }, { id: 'c', label: 'Tres' }];
  readonly active = signal('a');
}

@Component({
  imports: [NoticeComponent, StateMessageComponent],
  template: `
    <sn-notice tone="info" role="status">Texto<button snAction id="notice-action">Ver</button></sn-notice>
    <sn-state [kind]="kind()" message="Sin datos" reason="Aún no hay registros."><button snAction id="state-action">Crear</button></sn-state>
  `,
})
class MessagesHost {
  readonly kind = signal<'empty' | 'loading'>('empty');
}

describe('patrones compartidos', () => {
  afterEach(() => vi.unstubAllGlobals());

  const compact = (matches: boolean) =>
    vi.stubGlobal('matchMedia', () => ({ matches, addEventListener: () => undefined, removeEventListener: () => undefined }));

  describe('barra de filtros', () => {
    it('en pantallas anchas muestra los filtros en línea, sin botón', () => {
      compact(false);
      const fixture = TestBed.createComponent(FilterHost);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;
      expect(el.querySelector('#filter')).not.toBeNull();
      expect(el.querySelector('button')).toBeNull();
    });

    it('en móvil abre una hoja, cuenta los filtros activos y conserva los valores', () => {
      compact(true);
      const fixture = TestBed.createComponent(FilterHost);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;
      const toggle = () => el.querySelector<HTMLButtonElement>('.sn-toolbar button')!;
      expect(el.querySelector('#search')).not.toBeNull();
      expect(el.querySelector('#filter')).toBeNull();
      expect(toggle().textContent).toMatch(/Filtros\s*$/);

      toggle().click();
      fixture.detectChanges();
      const input = el.querySelector<HTMLInputElement>('sn-sheet #filter')!;
      input.value = 'x';
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      Array.from(el.querySelectorAll<HTMLButtonElement>('sn-sheet button')).find((b) => b.textContent?.includes('Ver resultados'))!.click();
      fixture.detectChanges();
      expect(el.querySelector('sn-sheet')).toBeNull();
      expect(toggle().textContent).toContain('Filtros (1)');

      toggle().click();
      fixture.detectChanges();
      expect(el.querySelector<HTMLInputElement>('#filter')!.value).toBe('x');
    });
  });

  it('pestañas: una sola en el orden de tabulación, y flechas, Inicio y Fin cambian la selección', () => {
    const fixture = TestBed.createComponent(TabsHost);
    fixture.detectChanges();
    const tabs = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('[role="tab"]'));
    const press = (i: number, key: string) => {
      tabs[i].dispatchEvent(new KeyboardEvent('keydown', { key }));
      fixture.detectChanges();
      return tabs.map((t) => t.getAttribute('aria-selected')).indexOf('true');
    };
    expect(tabs.map((t) => t.tabIndex)).toEqual([0, -1, -1]);
    expect(press(0, 'ArrowLeft')).toBe(2);
    expect(press(2, 'ArrowRight')).toBe(0);
    expect(press(0, 'End')).toBe(2);
    expect(press(2, 'Home')).toBe(0);
    expect(tabs[0].getAttribute('aria-controls')).toBe('panel-a');
  });

  it('aviso y estado vacío muestran su acción; al cargar no se ofrece', () => {
    const fixture = TestBed.createComponent(MessagesHost);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('sn-notice')!.classList).toContain('sn-notice--info');
    expect(el.querySelector('sn-notice #notice-action')).not.toBeNull();
    expect(el.querySelector('sn-state')!.textContent).toContain('Aún no hay registros.');
    expect(el.querySelector('#state-action')).not.toBeNull();
    fixture.componentInstance.kind.set('loading');
    fixture.detectChanges();
    expect(el.querySelector('#state-action')).toBeNull();
  });

  it('fila de cita: la respuesta del paciente no reemplaza el estado de la cita', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const view = appointmentRow(
      fakeAppointment({ id: 'a1', status: 'PROGRAMADA', confirmation: { status: 'RECHAZADA' } as never }),
      'America/Bogota',
    );
    const fixture = TestBed.createComponent(AppointmentRowComponent);
    for (const [name, value] of Object.entries({ ...view, link: ['/citas', 'a1'] })) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.status')!.textContent).toContain('Programada');
    expect(el.querySelector('.response')!.textContent).toContain('Paciente rechazó');
    for (const text of [view.time, view.patient, view.service]) {
      expect(el.textContent).toContain(text);
    }
    const action = el.querySelector('a[href="/citas/a1"]')!;
    expect(action.getAttribute('aria-label')).toContain(view.patient);
  });
});
