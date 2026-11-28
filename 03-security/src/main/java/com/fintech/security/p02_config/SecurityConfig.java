package com.fintech.security.p02_config;

import jakarta.servlet.DispatcherType;
import com.fintech.security.p01_jwt.JwtAuthenticationFilter;
import com.fintech.security.p01_jwt.JwtService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import javax.crypto.SecretKey;
import java.time.Clock;

import static org.springframework.http.HttpStatus.UNAUTHORIZED;

/**
 * Three filter chains, matched in {@code @Order}:
 * <ol>
 *   <li>{@code /oauth2-api/**}: standard Spring OAuth2 resource server (Bearer JWT via {@link JwtDecoder}).</li>
 *   <li>{@code /api/mtls/**}: X.509 client-certificate authentication (requires {@code server.ssl.client-auth=need}).</li>
 *   <li>everything else: custom {@link JwtAuthenticationFilter} + URL-level RBAC.</li>
 * </ol>
 * Stateless everywhere: no session, CSRF disabled because there is no cookie-based auth to forge.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity   // @PreAuthorize / @PostAuthorize on beans
public class SecurityConfig {

    @Bean
    @Order(1)
    SecurityFilterChain oauth2ResourceServerChain(HttpSecurity http, JwtDecoder jwtDecoder) throws Exception {
        http.securityMatcher("/oauth2-api/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/oauth2-api/payments/**").hasAuthority("SCOPE_payments:read")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o.jwt(j -> j.decoder(jwtDecoder).jwtAuthenticationConverter(jwtAuthenticationConverter())));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain mtlsChain(HttpSecurity http, UserDetailsService userDetailsService) throws Exception {
        http.securityMatcher("/api/mtls/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().hasRole("SERVICE"))
                .x509(x -> x.subjectPrincipalRegex("CN=(.*?)(?:,|$)").userDetailsService(userDetailsService))
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(UNAUTHORIZED)));
        return http.build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain apiChain(HttpSecurity http, JwtService jwtService) throws Exception {
        http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        // Spring Security 6 authorises every dispatcher type. The ERROR dispatch to /error only renders a
                        // status that was already decided (404, 400, or the 401/403 written by the entry point); if it
                        // required authentication, every error on a public endpoint would reach the client as 401.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/public/**", "/actuator/health/**").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/payments/**").hasAnyRole("TELLER", "ADMIN")
                        .anyRequest().authenticated())
                .addFilterBefore(new JwtAuthenticationFilter(jwtService), UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(UNAUTHORIZED)));
        return http.build();
    }

    /** Resource-server decoder sharing the HS256 key. In production: {@code NimbusJwtDecoder.withJwkSetUri(...)}. */
    @Bean
    JwtDecoder jwtDecoder(SecretKey key) {
        return NimbusJwtDecoder.withSecretKey(key).build();
    }

    /** Map {@code scope} -> SCOPE_x (default) and additionally {@code roles} -> ROLE_x. */
    static JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            var all = new java.util.ArrayList<org.springframework.security.core.GrantedAuthority>(scopes.convert(jwt));
            all.addAll(roles.convert(jwt));
            return all;
        });
        return converter;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder(); // {bcrypt} prefix, upgradable
    }

    @Bean
    UserDetailsService userDetailsService(UsersProperties users, PasswordEncoder encoder) {
        var manager = new InMemoryUserDetailsManager();
        for (UsersProperties.DemoUser u : users.users()) {
            manager.createUser(User.withUsername(u.username())
                    .password(encoder.encode(u.password()))
                    .roles(u.roles().toArray(String[]::new)).build());
        }
        // mTLS identities: the certificate CN is the username; no password is ever used.
        manager.createUser(User.withUsername("settlement-service").password("{noop}unused").roles("SERVICE").build());
        return manager;
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

}
