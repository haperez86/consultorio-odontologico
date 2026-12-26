import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';
import { signInWith } from './core/auth/testing';

describe('App · citas sin resolver', () => {
  function setup(permissions: string[]) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(App);
    signInWith(permissions);
    fixture.detectChanges();
    return http;
  }

  it('las pide al servidor al entrar, si el usuario puede crear citas', () => {
    const http = setup(['appointment:write']);
    http.expectOne('/api/appointments/operations').flush([]);
    http.verify();
  });

  it('no las pide sin ese permiso', () => {
    setup(['appointment:read']).verify();
  });
});
