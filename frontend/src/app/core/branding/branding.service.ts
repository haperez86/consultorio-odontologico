import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';

export interface Branding {
  clinicName: string;
  productName: string;
}

/**
 * Nombre comercial de respaldo, usado SOLO si la API de branding no responde. La fuente de verdad
 * es `clinic.display_name` (configurable). "Sonrisa" es el nombre técnico del producto: no se muestra.
 */
export const DEFAULT_CLINIC_NAME = 'Salud & Estética Dental';

/** Marca pública del consultorio (GET /api/public/branding). Sin valores inventados. */
@Injectable({ providedIn: 'root' })
export class BrandingService {
  private readonly http = inject(HttpClient);
  private readonly _branding = signal<Branding | null>(null);
  private loading = false;

  readonly branding = this._branding.asReadonly();
  /** Nombre visible del consultorio (nunca vacío). */
  readonly clinicName = computed(() => this._branding()?.clinicName?.trim() || DEFAULT_CLINIC_NAME);

  load(): void {
    if (this._branding() || this.loading) {
      return;
    }
    this.loading = true;
    this.http.get<Branding>('/api/public/branding').subscribe({
      next: (value) => {
        this._branding.set(value);
        this.loading = false;
      },
      error: () => {
        // Sin conexión o error: la pantalla sigue funcionando sin nombre del consultorio.
        this.loading = false;
      },
    });
  }
}
