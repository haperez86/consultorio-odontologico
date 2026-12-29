import { BrowserPlatformLocation, Location, PlatformLocation } from '@angular/common';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { App } from '../../app';
import { appConfig } from '../../app.config';
import { authInterceptor } from '../auth/auth.interceptor';
import { SessionService } from '../auth/session.service';
import { fakeUser } from '../auth/testing';
import { ODONTOGRAM_ENABLED } from '../../features/clinical/core/odontogram-feature';

type Reply = unknown | ((r: TestRequest) => void);

/** Aplicación completa (rutas, menú, historial e interceptor reales) con respuestas ficticias. Solo para pruebas. */
export class FullApp {
  http!: HttpTestingController;
  router!: Router;
  fixture!: ComponentFixture<App>;

  /** `replies`: respuesta de cada GET por URL. Los que no figuran quedan sin responder para que la prueba los controle. */
  constructor(readonly replies: Record<string, Reply>) {}

  async open(permissions: string[], ...urls: string[]): Promise<void> {
    history.replaceState(null, '', '/');
    TestBed.configureTestingModule({
      providers: [
        ...appConfig.providers,
        { provide: PlatformLocation, useClass: BrowserPlatformLocation },
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        // Version 1 ships without the odontogram; its integration tests keep running with it on.
        { provide: ODONTOGRAM_ENABLED, useValue: true },
      ],
    });
    this.http = TestBed.inject(HttpTestingController);
    this.router = TestBed.inject(Router);
    TestBed.inject(SessionService).login({ username: 'usuario.prueba@example.test', password: 'no-real' }).subscribe();
    this.http.expectOne('/api/auth/login').flush(fakeUser({ permissions }));
    this.fixture = TestBed.createComponent(App);
    this.router.setUpLocationChangeListener();
    for (const url of urls) {
      await this.router.navigateByUrl(url);
      await this.settle();
    }
  }

  async settle(): Promise<void> {
    for (let i = 0; i < 4 || (i < 200 && this.router.currentNavigation() && this.dialogs() === 0); i++) {
      await new Promise((resolve) => setTimeout(resolve, 5));
      this.fixture.detectChanges();
      for (const [url, reply] of Object.entries(this.replies)) {
        for (const r of this.http.match((q) => q.method === 'GET' && q.url === url)) {
          if (!r.cancelled) {
            typeof reply === 'function' ? reply(r) : r.flush(reply as object);
          }
        }
      }
    }
  }

  get el(): HTMLElement {
    return this.fixture.nativeElement as HTMLElement;
  }

  /** Avisos de salida abiertos. */
  dialogs(): number {
    return this.el.querySelectorAll('sn-unsaved-changes [role="dialog"]').length;
  }

  field<T extends HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement = HTMLTextAreaElement>(selector: string): T {
    return this.el.querySelector<T>(selector)!;
  }

  async type(selector: string, text: string): Promise<void> {
    const input = this.field(selector);
    input.value = text;
    input.dispatchEvent(new Event('input'));
    await this.settle();
  }

  button(text: string): HTMLButtonElement {
    const all = Array.from(this.el.querySelectorAll<HTMLButtonElement>('a, button'));
    const found = all.filter((b) => b.textContent!.replace(/\s+/g, ' ').trim().startsWith(text)).pop();
    if (!found) {
      throw new Error(`No está «${text}»`);
    }
    return found;
  }

  async press(text: string): Promise<void> {
    this.button(text).click();
    await this.settle();
  }

  async back(): Promise<void> {
    TestBed.inject(Location).back();
    await new Promise((resolve) => setTimeout(resolve, 30));
    await this.settle();
  }

  async forward(): Promise<void> {
    TestBed.inject(Location).forward();
    await new Promise((resolve) => setTimeout(resolve, 30));
    await this.settle();
  }

  /** Verdadero si cerrar o recargar la página mostraría el aviso del navegador. */
  unload(): boolean {
    const e = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(e);
    return e.defaultPrevented;
  }
}
