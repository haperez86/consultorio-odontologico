/** Contrato de API F0: respuesta de login y /api/auth/me. */
export interface AuthenticatedUser {
  id: number | string;
  username: string;
  displayName: string;
  roles: string[];
  permissions: string[];
  mustChangePassword: boolean;
}

export interface LoginRequest {
  username: string;
  password: string;
}

export interface ChangePasswordRequest {
  currentPassword: string;
  newPassword: string;
}

const ROLE_LABELS: Record<string, string> = {
  ADMIN: 'Administrador del consultorio',
  DENTIST: 'Odontólogo principal',
  ASSISTANT: 'Auxiliar / recepción',
};

export function roleLabel(code: string): string {
  return ROLE_LABELS[code] ?? code;
}
