import { TestBed } from '@angular/core/testing';
import { PdfFrameComponent } from './pdf-frame.component';

describe('PdfFrameComponent', () => {
  let created: Blob[];
  let revoked: string[];

  function open(blob = new Blob(['ficticio'], { type: 'text/html' })) {
    const fixture = TestBed.createComponent(PdfFrameComponent);
    fixture.componentRef.setInput('blob', blob);
    fixture.componentRef.setInput('label', 'Documento ficticio');
    fixture.detectChanges();
    return { fixture, frame: () => (fixture.nativeElement as HTMLElement).querySelector('iframe') };
  }

  beforeEach(() => {
    created = [];
    revoked = [];
    vi.stubGlobal('URL', Object.assign(URL, {
      createObjectURL: (b: Blob) => `blob:ficticio-${created.push(b)}`,
      revokeObjectURL: (u: string) => revoked.push(u),
    }));
  });
  afterEach(() => vi.unstubAllGlobals());

  it('muestra el archivo solo como PDF, aunque el servidor declare otro tipo', () => {
    const { frame } = open();
    expect(frame()!.getAttribute('src')).toBe('blob:ficticio-1');
    expect(frame()!.title).toBe('Documento ficticio');
    expect(created[0].type).toBe('application/pdf');
  });

  it('revoca la URL al cambiar de archivo y al cerrarse', () => {
    const { fixture, frame } = open();
    fixture.componentRef.setInput('blob', new Blob(['otro']));
    fixture.detectChanges();
    expect(revoked).toEqual(['blob:ficticio-1']);
    expect(frame()!.getAttribute('src')).toBe('blob:ficticio-2');
    fixture.destroy();
    expect(revoked).toEqual(['blob:ficticio-1', 'blob:ficticio-2']);
  });

  it('si el navegador no muestra PDF lo explica y no crea ninguna URL', () => {
    vi.stubGlobal('navigator', { ...navigator, pdfViewerEnabled: false });
    const { fixture, frame } = open();
    expect(frame()).toBeNull();
    expect(created).toEqual([]);
    expect(fixture.nativeElement.textContent).toContain('no puede mostrar el PDF');
  });
});
