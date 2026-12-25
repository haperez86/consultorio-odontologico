import { RowTag } from '../../shared/ui/appointment-row.component';
import { fullName } from '../../shared/util/format';
import { formatTimeRange } from './agenda-dates';
import {
  AppointmentResponse,
  REMINDER_LABELS,
  appointmentTitle,
  blockedReasonLabel,
  confirmationView,
  showsConfirmation,
  statusLabel,
  statusTone,
} from './agenda.models';

export interface AppointmentRowView {
  time: string;
  patient: string;
  service: string;
  status: RowTag;
  /** Respuesta del paciente por WhatsApp, aparte del estado de la cita. */
  response: RowTag | null;
  note: string | null;
  noteWarn: boolean;
}

/** Datos de una cita listos para `<sn-appointment-row>`. */
export function appointmentRow(a: AppointmentResponse, timeZone: string): AppointmentRowView {
  const reminder = a.reminder;
  const blocked = reminder?.status === 'BLOCKED';
  return {
    time: formatTimeRange(a.startsAt, a.endsAt, timeZone),
    patient: fullName(a.patient),
    service: appointmentTitle(a),
    status: { label: statusLabel(a.status), tone: statusTone(a.status) },
    response: showsConfirmation(a) && a.confirmation ? confirmationView(a.confirmation) : null,
    note: blocked
      ? `Recordatorio bloqueado. ${blockedReasonLabel(reminder.blockedReason)}`
      : reminder && reminder.status !== 'CANCELLED'
        ? REMINDER_LABELS[reminder.status]
        : null,
    noteWarn: blocked,
  };
}
