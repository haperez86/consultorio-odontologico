import { InjectionToken } from '@angular/core';

/**
 * The odontogram is not part of the first version (owner decision, 2026-12-28). Its code, endpoints and data stay for a
 * future one; turning this on brings the section back.
 */
export const ODONTOGRAM_ENABLED = new InjectionToken<boolean>('ODONTOGRAM_ENABLED', { providedIn: 'root', factory: () => false });
