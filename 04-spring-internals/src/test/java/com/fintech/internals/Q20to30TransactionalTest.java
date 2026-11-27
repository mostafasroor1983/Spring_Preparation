package com.fintech.internals;

import com.fintech.internals.p03_tx.AuditEventListener;
import com.fintech.internals.p03_tx.AuditRepository;
import com.fintech.internals.p03_tx.OuterTxService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Questions 20-30: @Transactional semantics against a real (H2) JDBC transaction manager. */
@SpringBootTest
class Q20to30TransactionalTest {

    @Autowired OuterTxService outer;
    @Autowired AuditRepository repo;
    @Autowired AuditEventListener listener;
    @Autowired PlatformTransactionManager txManager;

    @BeforeEach
    void clean() {
        repo.clear();
        listener.reset();
    }

    @Test
    @DisplayName("Q20: Which exceptions roll back by default?")
    void q20_runtimeExceptionRollsBackCheckedDoesNot() throws Exception {
        assertThatThrownBy(() -> outer.insertThenRuntimeException("rt")).isInstanceOf(IllegalStateException.class);
        assertThat(repo.all()).isEmpty();                                            // unchecked -> rollback

        assertThatThrownBy(() -> outer.insertThenCheckedException("checked")).isInstanceOf(Exception.class);
        assertThat(repo.all()).containsExactly("checked");                           // checked -> COMMIT (surprise!)
    }

    @Test
    @DisplayName("Q21: How do I roll back on a checked exception?")
    void q21_rollbackFor() {
        assertThatThrownBy(() -> outer.insertThenCheckedExceptionRollbackFor("checked-rf")).isInstanceOf(Exception.class);
        assertThat(repo.all()).isEmpty();
    }

    @Test
    @DisplayName("Q22: Why do I get UnexpectedRollbackException even though I caught the inner exception?")
    void q22_requiredJoinsAndMarksRollbackOnly() {
        assertThatThrownBy(() -> outer.outerSwallowsInnerRequiredFailure("x")).isInstanceOf(UnexpectedRollbackException.class);
        assertThat(repo.all()).isEmpty(); // one physical transaction; inner proxy marked it rollback-only
    }

    @Test
    @DisplayName("Q23: What does REQUIRES_NEW guarantee when the outer transaction fails?")
    void q23_requiresNewCommitsIndependently() {
        assertThatThrownBy(() -> outer.outerFailsAfterRequiresNew("y")).isInstanceOf(IllegalStateException.class);
        assertThat(repo.all()).containsExactly("y-requiresNew"); // audit survives, business row rolled back
        // Cost: second connection from the pool while the first is suspended -> pool exhaustion risk under load.
    }

    @Test
    @DisplayName("Q24: NESTED vs REQUIRES_NEW?")
    void q24_nestedUsesSavepoint() {
        outer.outerSurvivesNestedFailure("z");
        assertThat(repo.all()).containsExactly("z-outer"); // nested part rolled back to its savepoint, outer committed
        // NESTED: same connection, JDBC savepoint, outer rollback also undoes nested. Not supported by JTA/JPA (Hibernate) by default.
    }

    @Test
    @DisplayName("Q25: Why did my REQUIRES_NEW audit log disappear? (self-invocation)")
    void q25_selfInvocationIgnoresPropagation() {
        assertThatThrownBy(() -> outer.selfInvocationIgnoresRequiresNew("w")).isInstanceOf(IllegalStateException.class);
        assertThat(repo.all()).isEmpty(); // this.requiresNewInsertSelf() was a plain call inside the outer tx
    }

    @Test
    @DisplayName("Q26: What do readOnly and isolation actually do?")
    void q26_readOnlyAndIsolationAreAppliedToTheConnection() throws Exception {
        var flags = outer.readOnlySerializableFlags();
        assertThat(flags.get("readOnly")).isEqualTo(true);
        assertThat(flags.get("isolation")).isEqualTo(Connection.TRANSACTION_SERIALIZABLE);
        assertThat(flags.get("active")).isEqualTo(true);
        // readOnly: hint to the driver (PostgreSQL rejects writes), Hibernate sets FlushMode.MANUAL and skips dirty checking,
        // read-replica routing can key off TransactionSynchronizationManager.isCurrentTransactionReadOnly().
        var none = outer.noTransactionFlags();
        assertThat(none.get("active")).isEqualTo(false);
        assertThat(none.get("supports")).isEqualTo(false); // SUPPORTS runs non-transactionally when none exists
    }

    @Test
    @DisplayName("Q27: MANDATORY, NEVER, NOT_SUPPORTED: when do they throw or suspend?")
    void q27_mandatoryNeverNotSupported() {
        assertThatThrownBy(() -> outerInner().mandatory()).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> outer.callNeverInsideTransaction()).isInstanceOf(IllegalTransactionStateException.class);
        assertThat(outer.callNotSupportedInsideTransaction()).isFalse(); // outer tx suspended, runs without one
    }

    private com.fintech.internals.p03_tx.InnerTxService outerInner() {
        return innerService;
    }

    @Autowired com.fintech.internals.p03_tx.InnerTxService innerService;

    @Test
    @DisplayName("Q28: How is @Transactional(timeout) enforced?")
    void q28_timeoutIsCheckedWhenStatementsRun() {
        assertThatThrownBy(() -> outer.slowInsert("slow")).isInstanceOf(TransactionTimedOutException.class);
        assertThat(repo.all()).isEmpty();
        // Enforced cooperatively: DataSourceUtils.applyTransactionTimeout sets the remaining time as the JDBC statement
        // query timeout and throws if already expired. A method that never touches the DB after the deadline is not interrupted.
    }

    @Test
    @DisplayName("Q29: @TransactionalEventListener vs @EventListener inside a transaction?")
    void q29_transactionalEventListenerFiresOnlyAfterCommit() {
        outer.insertAndPublish("ok", false);
        assertThat(listener.immediate).containsExactly("ok");
        assertThat(listener.afterCommit).containsExactly("ok");

        listener.reset();
        assertThatThrownBy(() -> outer.insertAndPublish("fail", true)).isInstanceOf(IllegalStateException.class);
        assertThat(listener.immediate).containsExactly("fail");  // ran inside the doomed transaction
        assertThat(listener.afterCommit).isEmpty();              // never fired: this is why you use it for Kafka/email
    }

    @Test
    @DisplayName("Q30: Does @Transactional work on protected/private methods, and what is the programmatic alternative?")
    void q30_visibilityAndTransactionTemplate() {
        assertThat(AopUtils.isCglibProxy(outer)).isTrue();
        outer.callProtected("p");
        assertThat(repo.all()).containsExactly("p:false");  // self-invoked protected method: no transaction
        // Spring 6: protected/package-private methods ARE advised when called through the proxy; private never.

        TransactionTemplate template = new TransactionTemplate(txManager);
        assertThatCode(() -> assertThat(outer.countInNewTransactionViaTemplate(template)).isEqualTo(1)).doesNotThrowAnyException();
        // TransactionTemplate / TransactionalOperator: explicit boundaries, no proxy pitfalls, fine-grained control.
    }
}
