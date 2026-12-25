import { provideHttpClient, withInterceptors, withXsrfConfiguration } from '@angular/common/http';
import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { RouteReuseStrategy, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { routes } from './app.routes';
import { authInterceptor } from './core/auth/auth.interceptor';
import { IdentityReuseStrategy } from './core/navigation/identity-reuse.strategy';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(
      routes,
      withComponentInputBinding(),
      // Si se cancela un «Atrás» para seguir editando, el historial queda como estaba y no se pierde la entrada anterior.
      withRouterConfig({ canceledNavigationResolution: 'computed' }),
    ),
    // Cambiar de paciente, de orden o de laboratorio crea una pantalla nueva (solo en las rutas marcadas).
    { provide: RouteReuseStrategy, useExisting: IdentityReuseStrategy },
    provideHttpClient(
      withXsrfConfiguration({ cookieName: 'XSRF-TOKEN', headerName: 'X-XSRF-TOKEN' }),
      withInterceptors([authInterceptor]),
    ),
  ],
};
