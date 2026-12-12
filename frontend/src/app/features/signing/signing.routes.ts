import { Routes } from '@angular/router';
import { SigningPage } from './signing.page';

/** Firma remota pública. El padre la monta en `firmar`, fuera del shell autenticado. */
export const SIGNING_ROUTES: Routes = [{ path: '', component: SigningPage }];
