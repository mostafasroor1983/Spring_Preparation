package com.fintech.db.p03_service;

import com.fintech.db.p01_domain.WorkItem;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Database-as-queue with {@code FOR UPDATE SKIP LOCKED}: concurrent workers claim disjoint batches without
 * blocking each other. Rows locked by another in-flight transaction are simply skipped.
 *
 * <p>Dialect note: PostgreSQL evaluates {@code LIMIT n} <em>after</em> skipping locked rows, so one statement
 * returns n claimable rows. H2 (2.2) applies the limit first and then skips, which can return an empty batch while
 * unlocked rows exist. The portable fallback used for H2 probes candidate ids one by one with
 * {@code where id = ? for update skip locked} until the batch is full.</p>
 */
@Service
public class WorkQueueService {

    private final EntityManager em;
    private final boolean limitAfterLocking;

    public WorkQueueService(EntityManager em) {
        this.em = em;
        String dialect = em.getEntityManagerFactory().unwrap(SessionFactoryImplementor.class)
                .getJdbcServices().getDialect().getClass().getSimpleName();
        this.limitAfterLocking = dialect.contains("PostgreSQL");
    }

    /** Must be called inside an existing transaction (the caller decides how long to hold the locks). */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<WorkItem> claimBatch(String worker, int batchSize) {
        List<WorkItem> items = limitAfterLocking ? claimSingleStatement(batchSize) : claimByProbing(batchSize);
        items.forEach(i -> i.claim(worker));
        em.unwrap(Session.class).flush();
        return items;
    }

    @SuppressWarnings("unchecked")
    private List<WorkItem> claimSingleStatement(int batchSize) {
        return em.createNativeQuery(
                        "select * from work_items where status = 'NEW' order by id limit :n for update skip locked", WorkItem.class)
                .setParameter("n", batchSize)
                .getResultList();
    }

    @SuppressWarnings("unchecked")
    private List<WorkItem> claimByProbing(int batchSize) {
        List<Number> candidates = em.createNativeQuery("select id from work_items where status = 'NEW' order by id").getResultList();
        List<WorkItem> claimed = new ArrayList<>();
        for (Number id : candidates) {
            if (claimed.size() == batchSize) break;
            List<WorkItem> one = em.createNativeQuery(
                            "select * from work_items where id = :id and status = 'NEW' for update skip locked", WorkItem.class)
                    .setParameter("id", id.longValue())
                    .getResultList();
            claimed.addAll(one); // empty when another worker holds the row
        }
        return claimed;
    }
}
