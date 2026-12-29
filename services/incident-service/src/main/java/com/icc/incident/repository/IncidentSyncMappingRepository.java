package com.icc.incident.repository;

import com.icc.incident.entity.IncidentSyncMapping;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for querying and persisting {@link IncidentSyncMapping} records.
 */
public interface IncidentSyncMappingRepository extends JpaRepository<IncidentSyncMapping, Long> {

    /**
     * Finds a sync mapping by its ServiceNow {@code sys_id}.
     *
     * @param snSysId ServiceNow incident {@code sys_id}
     * @return matching sync mapping if present
     */
    Optional<IncidentSyncMapping> findBySnSysId(String snSysId);

    /**
     * Finds a sync mapping by its canonical ServiceNow incident number.
     *
     * @param incidentNumber incident number (e.g., {@code INC0010001})
     * @return matching sync mapping if present
     */
    Optional<IncidentSyncMapping> findByIncidentNumber(String incidentNumber);

    /**
     * Finds all sync mappings matching any of the supplied ServiceNow {@code sys_id} values.
     *
     * @param snSysIds list of ServiceNow {@code sys_id} values
     * @return matching sync mappings
     */
    List<IncidentSyncMapping> findBySnSysIdIn(List<String> snSysIds);

    /**
     * Finds sync mappings in the specified status whose retry count is below {@code maxRetries}.
     *
     * @param syncStatus sync status to filter by
     * @param maxRetries exclusive upper bound on {@code syncRetryCount}
     * @return matching sync mappings eligible for retry
     */
    List<IncidentSyncMapping> findBySyncStatusAndSyncRetryCountLessThan(String syncStatus, int maxRetries);
}
