import { AppointmentResponse } from './agenda.models';
import { dayKey, minutesOfDay } from './agenda-dates';

/** Bloque de cita posicionado dentro de la columna de un día (minutos desde la medianoche). */
export interface PositionedBlock {
  appointment: AppointmentResponse;
  startMin: number;
  endMin: number;
  /** Columna dentro de un grupo de citas que se solapan, y total de columnas del grupo. */
  lane: number;
  lanes: number;
}

/** Minutos de inicio/fin de la cita dentro del día `key` (recortados al día; una cita no cruza medianoche en la práctica). */
export function blockRange(a: AppointmentResponse, key: string, timeZone: string): { startMin: number; endMin: number } {
  const startsToday = dayKey(a.startsAt, timeZone) === key;
  const endsToday = dayKey(new Date(new Date(a.endsAt).getTime() - 1), timeZone) === key;
  const startMin = startsToday ? minutesOfDay(a.startsAt, timeZone) : 0;
  const endMin = endsToday ? minutesOfDay(new Date(new Date(a.endsAt).getTime() - 1), timeZone) + 1 : 24 * 60;
  return { startMin, endMin: Math.max(endMin, startMin + 5) };
}

/**
 * Posiciona las citas de un día y reparte en carriles las que se solapan (solo ocurre con citas que ya no
 * ocupan franja, p. ej. canceladas, cuando se muestran junto a otra cita).
 */
export function layoutDay(items: AppointmentResponse[], key: string, timeZone: string): PositionedBlock[] {
  const blocks = items
    .filter((a) => dayKey(a.startsAt, timeZone) === key)
    .map((appointment) => ({ appointment, ...blockRange(appointment, key, timeZone), lane: 0, lanes: 1 }))
    .sort((a, b) => a.startMin - b.startMin || a.endMin - b.endMin);

  let cluster: PositionedBlock[] = [];
  let clusterEnd = -1;
  const flush = () => {
    const lanes = cluster.reduce((m, b) => Math.max(m, b.lane + 1), 1);
    cluster.forEach((b) => (b.lanes = lanes));
    cluster = [];
  };
  const laneEnds: number[] = [];
  for (const b of blocks) {
    if (b.startMin >= clusterEnd) {
      flush();
      laneEnds.length = 0;
    }
    let lane = laneEnds.findIndex((end) => end <= b.startMin);
    if (lane === -1) {
      lane = laneEnds.length;
    }
    laneEnds[lane] = b.endMin;
    b.lane = lane;
    cluster.push(b);
    clusterEnd = cluster.length === 1 ? b.endMin : Math.max(clusterEnd, b.endMin);
  }
  flush();
  return blocks;
}
