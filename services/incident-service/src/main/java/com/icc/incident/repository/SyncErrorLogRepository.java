package com.icc.incident.repository;

import com.icc.incident.entity.SyncErrorLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Spring Data JPA repository for querying and updating {@link SyncErrorLog} entries.
 */
public interface SyncErrorLogRepository extends JpaRepository<SyncErrorLog, Long> {

    /**
     * Lists unresolved sync error entries with fewer retries than {@code maxRetries}, ordered oldest first.
     *
     * @param maxRetries exclusive upper bound on {@code retryCount}
     * @return unresolved error logs eligible for retry
     */
    List<SyncErrorLog> findByResolvedFalseAndRetryCountLessThanOrderByIdAsc(int maxRetries);
}
