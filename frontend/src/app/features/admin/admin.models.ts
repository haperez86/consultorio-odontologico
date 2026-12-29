export interface AdminUser {
  id: string;
  username: string;
  email: string | null;
  displayName: string;
  enabled: boolean;
  locked: boolean;
  mustChangePassword: boolean;
  roles: string[];
  lastLoginAt: string | null;
  createdAt: string;
}

export interface CreatedUser {
  user: AdminUser;
  temporaryPassword: string;
}

export interface TemporaryPassword {
  userId: string;
  temporaryPassword: string;
}

export interface RoleDefinition {
  code: string;
  name: string;
  description: string;
  permissions: string[];
}

/** `GET/PUT /api/clinic`. The update does not take `updatedAt`. */
export interface ClinicSettings {
  displayName: string;
  legalName: string | null;
  tagline: string | null;
  phone: string | null;
  email: string | null;
  address: string | null;
  city: string | null;
  primaryColor: string | null;
  accentColor: string | null;
  timezone: string;
}
