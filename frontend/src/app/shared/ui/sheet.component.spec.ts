import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { SheetComponent } from './sheet.component';

@Component({
  imports: [SheetComponent],
  template: `
    @if (open()) {
      <sn-sheet heading="Título de prueba" (closed)="open.set(false)">
        <input id="a" /><button id="b" type="button">Aceptar</button>
      </sn-sheet>
    }
  `,
})
class HostComponent {
  readonly open = signal(true);
}

describe('SheetComponent', () => {
  it('es un diálogo modal etiquetado y cierra con Escape', () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const dialog = el.querySelector('[role="dialog"]')!;
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(el.querySelector(`#${dialog.getAttribute('aria-labelledby')}`)?.textContent).toContain('Título de prueba');
    dialog.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(el.querySelector('sn-sheet')).toBeNull();
  });

  it('el fondo cierra y el foco inicial va al primer campo', async () => {
    const fixture = TestBed.createComponent(HostComponent);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
    await Promise.resolve();
    expect(document.activeElement?.id).toBe('a');
    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.backdrop')!.click();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('sn-sheet')).toBeNull();
    fixture.nativeElement.remove();
  });

  it('atrapa el foco: Tab en el último elemento vuelve al primero', () => {
    const fixture = TestBed.createComponent(HostComponent);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    el.querySelector<HTMLElement>('#b')!.focus();
    el.querySelector('[role="dialog"]')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true }));
    expect(document.activeElement?.classList.contains('sheet__close')).toBe(true);
    el.remove();
  });
});
