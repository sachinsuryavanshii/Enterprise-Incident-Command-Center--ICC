package com.icc.rca.repository;

import com.icc.rca.entity.ProblemSyncMapping;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Spring Data JPA repository for {@link ProblemSyncMapping} records. */
public interface ProblemSyncMappingRepository extends JpaRepository<ProblemSyncMapping, Long> {

    /** Finds a problem sync mapping by ServiceNow record sys_id. */
    Optional<ProblemSyncMapping> findBySnSysId(String snSysId);

    /** Finds a problem sync mapping by ServiceNow problem number. */
    Optional<ProblemSyncMapping> findByProblemNumber(String problemNumber);

    /** Finds all problem sync mappings matching any of the given ServiceNow sys_ids. */
    List<ProblemSyncMapping> findBySnSysIdIn(List<String> snSysIds);
}
