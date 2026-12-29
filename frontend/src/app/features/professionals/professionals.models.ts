export interface ProfessionalResponse {
  id: string;
  fullName: string;
  title: string | null;
  specialty: string | null;
  licenseNumber: string | null;
  displayOrder: number;
  active: boolean;
}

export interface ProfessionalRequest {
  fullName: string;
  title: string | null;
  specialty: string | null;
  licenseNumber: string | null;
  displayOrder: number | null;
}

export interface ProfessionalLink {
  id: string;
  userId: string;
  username: string;
  userDisplayName: string;
  professionalId: string;
  professionalName: string;
  licenseNumber: string | null;
  linkedAt: string;
  linkedBy: string;
  note: string | null;
  unlinkedAt: string | null;
  unlinkedBy: string | null;
  unlinkReason: string | null;
  current: boolean;
}

export interface AccountSummary {
  id: string;
  username: string;
  displayName: string;
  enabled: boolean;
  locked: boolean;
  roles: string[];
}

/** Warnings shown next to a profile; they never block saving (the backend owns the rules). */
export type ProfileFlag = 'INCOMPLETE' | 'DUPLICATE_LICENSE' | 'DUPLICATE_NAME';

export const FLAG_LABELS: Record<ProfileFlag, string> = {
  INCOMPLETE: 'Información incompleta',
  DUPLICATE_LICENSE: 'Registro profesional repetido',
  DUPLICATE_NAME: 'Nombre repetido',
};

function norm(value: string | null | undefined): string {
  return (value ?? '').normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/\s+/g, ' ').trim().toLowerCase();
}

/** Flags for every profile: missing title/specialty/license, and license or name shared with another profile. */
export function profileFlags(all: ProfessionalResponse[]): Map<string, ProfileFlag[]> {
  const licenses = new Map<string, number>();
  const names = new Map<string, number>();
  for (const p of all) {
    const l = norm(p.licenseNumber);
    const n = norm(p.fullName);
    if (l) licenses.set(l, (licenses.get(l) ?? 0) + 1);
    if (n) names.set(n, (names.get(n) ?? 0) + 1);
  }
  const out = new Map<string, ProfileFlag[]>();
  for (const p of all) {
    const flags: ProfileFlag[] = [];
    if (!norm(p.title) || !norm(p.specialty) || !norm(p.licenseNumber)) flags.push('INCOMPLETE');
    if ((licenses.get(norm(p.licenseNumber)) ?? 0) > 1) flags.push('DUPLICATE_LICENSE');
    if ((names.get(norm(p.fullName)) ?? 0) > 1) flags.push('DUPLICATE_NAME');
    out.set(p.id, flags);
  }
  return out;
}

export function missingFields(p: ProfessionalResponse): string[] {
  const out: string[] = [];
  if (!norm(p.title)) out.push('título');
  if (!norm(p.specialty)) out.push('especialidad');
  if (!norm(p.licenseNumber)) out.push('registro profesional');
  return out;
}
