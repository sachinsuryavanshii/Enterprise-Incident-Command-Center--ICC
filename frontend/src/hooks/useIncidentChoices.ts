import { useQuery } from '@tanstack/react-query';
import { incidentApi, unwrap } from '../api/client';

/** Fetches ServiceNow incident categories, workflow states, and close codes from `/api/incidents/metadata`. */
export function useIncidentMetadata(enabled = true) {
  return useQuery({
    queryKey: ['incidents', 'metadata'],
    queryFn: () => unwrap(incidentApi.GET('/api/incidents/metadata')),
    staleTime: 60 * 1000,
    enabled,
  });
}

/** Fetches ServiceNow subcategory choices for a selected incident category when enabled and non-empty. */
export function useIncidentSubcategories(category: string, enabled = true) {
  const normalized = category.trim();
  return useQuery({
    queryKey: ['incidents', 'subcategories', normalized],
    queryFn: () =>
      unwrap(
        incidentApi.GET('/api/incidents/subcategories', {
          params: { query: { category: normalized } },
        }),
      ),
    staleTime: 60 * 1000,
    enabled: enabled && normalized.length > 0,
  });
}
