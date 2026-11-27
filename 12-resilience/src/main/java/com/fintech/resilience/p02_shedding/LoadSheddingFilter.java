package com.fintech.resilience.p02_shedding;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Servlet-level shedding: reports are LOW priority, everything else HIGH. 503 + Retry-After when shed. */
@Component
public class LoadSheddingFilter extends OncePerRequestFilter {

    private final LoadShedder shedder;

    public LoadSheddingFilter() {
        this(new LoadShedder(64, 48));
    }

    LoadSheddingFilter(LoadShedder shedder) {   // tests inject a tiny shedder
        this.shedder = shedder;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        LoadShedder.Priority p = req.getRequestURI().startsWith("/api/reports") ? LoadShedder.Priority.LOW : LoadShedder.Priority.HIGH;
        try {
            shedder.execute(p, () -> {
                try {
                    chain.doFilter(req, res);
                } catch (IOException | ServletException e) {
                    throw new Tunnel(e);           // carry checked exceptions through the Supplier...
                }
                return null;
            });
        } catch (LoadShedder.SheddedException e) {
            res.setStatus(503);
            res.setHeader("Retry-After", "1");
        } catch (Tunnel t) {                       // ...and rethrow them unchanged, so the container sees the original
            if (t.getCause() instanceof IOException io) throw io;
            throw (ServletException) t.getCause();
        }
    }

    public LoadShedder shedder() { return shedder; }

    private static final class Tunnel extends RuntimeException {
        Tunnel(Exception cause) { super(cause); }
    }
}
