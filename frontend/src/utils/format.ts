/** Formats an ISO timestamp into a short localized date and time, or an em dash when absent. */
export function formatDateTime(value?: string | null): string {
  if (!value) return '—';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return value;
  return d.toLocaleString(undefined, {
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
}

/** Formats an ISO timestamp into a short localized month and day string, or an em dash when absent. */
export function formatShortDate(value?: string | null): string {
  if (!value) return '—';
  const d = new Date(value);
  if (Number.isNaN(d.getTime())) return value;
  return d.toLocaleDateString(undefined, { month: 'short', day: 'numeric' });
}

/** Maps a numeric ServiceNow priority (1 to 5) to its human-readable display label. */
export function priorityLabel(priority?: number | null): string {
  switch (priority) {
    case 1:
      return 'P1 · Critical';
    case 2:
      return 'P2 · High';
    case 3:
      return 'P3 · Moderate';
    case 4:
      return 'P4 · Low';
    case 5:
      return 'P5 · Planning';
    default:
      return priority != null ? `P${priority}` : '—';
  }
}

/** Maps a numeric impact or urgency level (1 to 3) to its display label. */
export function impactUrgencyLabel(level?: number | null): string {
  switch (level) {
    case 1:
      return '1 · High';
    case 2:
      return '2 · Medium';
    case 3:
      return '3 · Low';
    default:
      return level != null ? String(level) : '—';
  }
}
