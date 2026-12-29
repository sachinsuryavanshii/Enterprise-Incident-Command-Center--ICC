package com.icc.majorincident.repository;

import com.icc.majorincident.entity.MajorIncidentSyncMapping;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Spring Data JPA repository for {@link MajorIncidentSyncMapping} records. */
public interface MajorIncidentSyncMappingRepository extends JpaRepository<MajorIncidentSyncMapping, Long> {

    /** Finds a sync mapping by ServiceNow record sys_id. */
    Optional<MajorIncidentSyncMapping> findBySnSysId(String snSysId);

    /** Finds a sync mapping by ServiceNow incident number. */
    Optional<MajorIncidentSyncMapping> findByIncidentNumber(String incidentNumber);

    /** Finds all sync mappings matching any of the given ServiceNow sys_ids. */
    List<MajorIncidentSyncMapping> findBySnSysIdIn(List<String> snSysIds);
}
