import { afterEach } from 'vitest';

/** Las pruebas de un mismo proceso comparten `localStorage`: una marca de sesión no debe pasar a la siguiente. */
afterEach(() => localStorage.clear());
