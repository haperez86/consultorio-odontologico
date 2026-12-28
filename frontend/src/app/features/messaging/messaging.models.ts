export type ProviderCode = 'SIMULATED' | 'WHATSAPP_CLOUD';
export type ConnectionStatus = 'SIMULATED' | 'NOT_CONFIGURED' | 'PENDING' | 'CONNECTED' | 'PAUSED' | 'ERROR';
export type MessageStatus = 'PENDING' | 'SENDING' | 'SENT' | 'DELIVERED' | 'READ' | 'FAILED' | 'BLOCKED' | 'CANCELLED' | 'DEAD';
export type MessageKind = 'REMINDER' | 'CREATED_NOTICE' | 'CANCELLED_NOTICE' | 'RESCHEDULED_NOTICE';
export type SimulationOutcome = 'DELIVER' | 'FAIL_TRANSIENT' | 'FAIL_PERMANENT';
export type ApprovalStatus = 'DRAFT' | 'PENDING' | 'APPROVED' | 'REJECTED' | 'PAUSED' | 'DISABLED';
export type Readiness =
  | 'NOT_CONFIGURED'
  | 'CONFIGURED_DISABLED'
  | 'SIMULATION_ACTIVE'
  | 'CONNECTION_VALIDATED'
  | 'REAL_SEND_ENABLED';
export type BadgeToneName = 'info' | 'ok' | 'warn' | 'danger' | 'muted';

export interface Connection {
  provider: ProviderCode;
  simulation: boolean;
  status: ConnectionStatus;
  displayPhone: string | null;
  displayName: string | null;
  wabaId: string | null;
  phoneNumberId: string | null;
  qualityRating: string | null;
  tokenConfigured: boolean;
  lastCheckedAt: string | null;
  readiness: Readiness;
  realSendEnabled: boolean;
  appSecretConfigured: boolean;
  verifyTokenConfigured: boolean;
  allowedRecipients: number;
  allowAnyRecipient: boolean;
  graphApiVersion: string;
  lastCheckError: string | null;
  /** Values Spring resolved at startup from every property source; read-only. */
  messagingEnabled: boolean;
  correlationDataEnabled: boolean;
}

export interface ConnectionUpdate {
  provider: ProviderCode;
  displayPhone: string | null;
  displayName: string | null;
  wabaId: string | null;
  phoneNumberId: string | null;
}

/** Qué pasa si el paciente no responde a tiempo. En ambos casos la cita no se toca y la falta de respuesta nunca confirma. */
export type NoResponseAction = 'MARK_EXPIRED' | 'KEEP_PENDING';

export const NO_RESPONSE_LABELS: Record<NoResponseAction, string> = {
  MARK_EXPIRED: 'Marcar la solicitud como vencida',
  KEEP_PENDING: 'Dejarla pendiente (sin respuesta) hasta la hora de la cita',
};

export interface MessagingSettings {
  notificationsEnabled: boolean;
  notifyOnCreate: boolean;
  notifyOnCancel: boolean;
  notifyOnReschedule: boolean;
  remindersEnabled: boolean;
  reminderLeadMinutes: number | null;
  sendWindowStart: string | null;
  sendWindowEnd: string | null;
  simulationOutcome: SimulationOutcome;
  maxAttempts: number;
  /** Recordatorio adicional, minutos antes de la cita (debe ser menor que la anticipación del primero). */
  reminderFollowupLeadMinutes: number | null;
  /** Tiempo que tiene el paciente para responder, en minutos desde que se pide. */
  confirmationWindowMinutes: number | null;
  noResponseAction: NoResponseAction;
}

export type SettingsUpdate = Omit<MessagingSettings, 'maxAttempts'>;

export interface MessageTemplate {
  id: string;
  code: string;
  kind: MessageKind;
  metaName: string | null;
  language: string;
  category: string;
  approvalStatus: ApprovalStatus;
  bodyPreview: string;
  variables: string[];
  active: boolean;
  /** Meta's quality score for the template (GREEN, YELLOW, RED, UNKNOWN), once Meta reports one. */
  qualityScore?: string | null;
}

export interface OutboundMessage {
  id: string;
  kind: MessageKind;
  status: MessageStatus;
  simulated: boolean;
  provider: string;
  patientId: string | null;
  patientName: string | null;
  appointmentId: string | null;
  toPhoneMasked: string | null;
  renderedText: string | null;
  attempts: number;
  maxAttempts: number;
  errorCode: string | null;
  errorDetail: string | null;
  blockedReason: string | null;
  scheduledFor: string | null;
  createdAt: string;
  sentAt: string | null;
  deliveredAt: string | null;
  providerMessageId: string | null;
}

export interface MessageHistoryEntry {
  status: MessageStatus;
  detail: string | null;
  at: string;
}

export interface ProcessResult {
  processed: number;
  sent: number;
  failed: number;
  blocked: number;
  retried: number;
}

export const MESSAGE_STATUSES: MessageStatus[] = ['PENDING', 'SENDING', 'SENT', 'DELIVERED', 'READ', 'FAILED', 'BLOCKED', 'CANCELLED', 'DEAD'];

const STATUS_LABELS: Record<MessageStatus, string> = {
  PENDING: 'Pendiente',
  SENDING: 'Enviando',
  SENT: 'Enviado',
  DELIVERED: 'Entregado',
  READ: 'Leído',
  FAILED: 'Fallido',
  BLOCKED: 'Bloqueado',
  CANCELLED: 'Cancelado',
  DEAD: 'Agotado',
};

const STATUS_TONES: Record<MessageStatus, BadgeToneName> = {
  PENDING: 'warn',
  SENDING: 'warn',
  SENT: 'ok',
  DELIVERED: 'ok',
  READ: 'ok',
  FAILED: 'danger',
  BLOCKED: 'danger',
  CANCELLED: 'muted',
  DEAD: 'danger',
};

/** Simulated messages always carry the qualifier: a simulation is never presented as a real delivery. */
export function statusLabel(status: MessageStatus, simulated: boolean): string {
  return simulated ? `${STATUS_LABELS[status]} (simulado)` : STATUS_LABELS[status];
}

export function statusTone(status: MessageStatus): BadgeToneName {
  return STATUS_TONES[status];
}

export function statusFilterLabel(status: MessageStatus): string {
  return STATUS_LABELS[status];
}

const KIND_LABELS: Record<MessageKind, string> = {
  REMINDER: 'Recordatorio de cita',
  CREATED_NOTICE: 'Confirmación de cita',
  CANCELLED_NOTICE: 'Cancelación de cita',
  RESCHEDULED_NOTICE: 'Reprogramación de cita',
};

export function kindLabel(kind: MessageKind): string {
  return KIND_LABELS[kind] ?? kind;
}

const REASONS: Record<string, string> = {
  NO_OPT_IN: 'El paciente no autorizó recibir mensajes por WhatsApp.',
  CONSENT_WITHDRAWN: 'El paciente retiró su consentimiento.',
  INACTIVE: 'El paciente está inactivo.',
  NO_PHONE: 'El paciente no tiene teléfono registrado.',
  INVALID_PHONE: 'El teléfono del paciente no es válido.',
  APPOINTMENT_PAST: 'La cita ya había empezado cuando se iba a enviar.',
  TEMPLATE_UNAVAILABLE: 'No hay una plantilla activa para este aviso.',
  TEMPLATE_NOT_APPROVED: 'La plantilla aún no está aprobada.',
  SIM_TRANSIENT: 'Falla temporal simulada.',
  SIM_PERMANENT: 'Falla permanente simulada.',
  PROVIDER_ERROR: 'El proveedor falló de forma inesperada.',
};

/** Plain-Spanish reason for a known code; unknown codes are shown as received. */
export function reasonLabel(code: string | null): string | null {
  if (!code) {
    return null;
  }
  return REASONS[code] ?? code;
}

export const CONNECTION_STATUS: Record<ConnectionStatus, { label: string; tone: BadgeToneName }> = {
  SIMULATED: { label: 'Simulación', tone: 'info' },
  NOT_CONFIGURED: { label: 'Sin configurar', tone: 'muted' },
  PENDING: { label: 'Pendiente de verificación', tone: 'warn' },
  CONNECTED: { label: 'Conectado', tone: 'ok' },
  PAUSED: { label: 'En pausa', tone: 'warn' },
  ERROR: { label: 'Con error', tone: 'danger' },
};

export const PROVIDER_LABELS: Record<ProviderCode, string> = {
  SIMULATED: 'Simulado',
  WHATSAPP_CLOUD: 'WhatsApp Cloud API',
};

export const OUTCOME_LABELS: Record<SimulationOutcome, string> = {
  DELIVER: 'Entrega simulada',
  FAIL_TRANSIENT: 'Fallo temporal simulado (con reintentos)',
  FAIL_PERMANENT: 'Fallo permanente simulado',
};

export const APPROVAL_LABELS: Record<ApprovalStatus, { label: string; tone: BadgeToneName }> = {
  DRAFT: { label: 'Borrador (sin aprobación de Meta)', tone: 'muted' },
  PENDING: { label: 'En revisión de Meta', tone: 'warn' },
  APPROVED: { label: 'Aprobada', tone: 'ok' },
  REJECTED: { label: 'Rechazada', tone: 'danger' },
  PAUSED: { label: 'En pausa', tone: 'warn' },
  DISABLED: { label: 'Deshabilitada', tone: 'danger' },
};

/** Where the account stands. A validated connection is never permission to send. */
export const READINESS: Record<Readiness, { label: string; tone: BadgeToneName; help: string }> = {
  NOT_CONFIGURED: { label: 'No configurado', tone: 'muted', help: 'Faltan credenciales o el número empresarial en el servidor.' },
  CONFIGURED_DISABLED: { label: 'Configurado pero desactivado', tone: 'warn', help: 'Hay credenciales, pero el envío real no está habilitado.' },
  SIMULATION_ACTIVE: { label: 'Simulación activa', tone: 'info', help: 'No se envía nada a pacientes reales.' },
  CONNECTION_VALIDATED: { label: 'Conexión real validada', tone: 'ok', help: 'Meta respondió. Validar la conexión no autoriza enviar mensajes.' },
  REAL_SEND_ENABLED: { label: 'Envíos reales habilitados', tone: 'danger', help: 'Los mensajes de la cola salen a Meta.' },
};
