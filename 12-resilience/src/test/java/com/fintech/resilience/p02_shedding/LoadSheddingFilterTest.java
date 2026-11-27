package com.fintech.resilience.p02_shedding;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoadSheddingFilterTest {

    @Test
    void checkedExceptionsFromTheChainPropagateUnchanged() {
        var filter = new LoadSheddingFilter(new LoadShedder(4, 2));
        var req = new MockHttpServletRequest("GET", "/api/payments");
        assertThatThrownBy(() -> filter.doFilter(req, new MockHttpServletResponse(), (rq, rs) -> { throw new IOException("client aborted"); }))
                .isExactlyInstanceOf(IOException.class).hasMessage("client aborted");
        assertThatThrownBy(() -> filter.doFilter(req, new MockHttpServletResponse(), (rq, rs) -> { throw new ServletException("broken"); }))
                .isExactlyInstanceOf(ServletException.class);
        assertThat(filter.shedder().inFlight()).isZero();      // permits released on failure
    }

    @Test
    void failureInjection_overloadShedsReportsWith503AndRetryAfter() throws Exception {
        var filter = new LoadSheddingFilter(new LoadShedder(2, 1));
        CountDownLatch inside = new CountDownLatch(1), release = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        pool.submit(() -> {
            filter.doFilter(new MockHttpServletRequest("GET", "/api/payments"), new MockHttpServletResponse(),
                    (rq, rs) -> { inside.countDown(); try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
            return null;
        });
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

        var report = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/reports/daily"), report, (rq, rs) -> { throw new AssertionError("must not run"); });
        assertThat(report.getStatus()).isEqualTo(503);
        assertThat(report.getHeader("Retry-After")).isEqualTo("1");

        var payment = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/payments"), payment, (rq, rs) -> ((jakarta.servlet.http.HttpServletResponse) rs).setStatus(201));
        assertThat(payment.getStatus()).isEqualTo(201);         // high priority still admitted

        release.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
    }
}
