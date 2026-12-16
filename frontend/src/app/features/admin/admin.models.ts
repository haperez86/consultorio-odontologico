export interface AdminUser {
  id: string;
  email: string;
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
