package com.fintech.integrity.p02_audit;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AuditEventRepository extends JpaRepository<AuditEvent, Long> {
    /** Keyset page: the next {@code limit} events after {@code afterId}, in chain order. */
    @Query("select e from AuditEvent e where e.id > :afterId order by e.id")
    List<AuditEvent> findPageAfter(@Param("afterId") long afterId, Limit limit);
    List<AuditEvent> findByEntityTypeAndEntityIdOrderByIdAsc(String entityType, String entityId);
}
