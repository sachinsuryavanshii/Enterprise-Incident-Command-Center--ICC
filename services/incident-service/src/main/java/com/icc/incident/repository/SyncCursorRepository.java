package com.icc.incident.repository;

import com.icc.incident.entity.SyncCursor;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for persisting {@link SyncCursor} polling watermarks.
 */
public interface SyncCursorRepository extends JpaRepository<SyncCursor, String> {
}
