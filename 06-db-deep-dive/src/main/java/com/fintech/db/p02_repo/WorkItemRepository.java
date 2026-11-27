package com.fintech.db.p02_repo;

import com.fintech.db.p01_domain.WorkItem;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkItemRepository extends JpaRepository<WorkItem, Long> {
}
