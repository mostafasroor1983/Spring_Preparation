# 03 Security: Interview Guide

> Spring Security filter chains, JWT (JJWT 0.12), RBAC and method security, OAuth2 resource server, mTLS with a real TLS handshake, password storage.
> Code: `com.fintech.security` · Run: `mvn -q test -pl 03-security`

---

## 1. The 60-second pitch

Security in a payments API comes down to three questions:

- **Who are you?** Authentication: a JWT, an OAuth2 access token, or a client certificate.
- **What may you do?** Authorisation at two levels: URL rules, and object-level method security such as "only the owner or an admin".
- **Can we prove it?** Audit trails, short-lived credentials, and no secrets in the repo.

This module runs **three ordered `SecurityFilterChain`s** in one app:

| Paths | Chain |
|---|---|
| `/oauth2-api/**` | Standard OAuth2 resource server |
| `/api/mtls/**` | X.509 client certificates |
| Everything else | Custom JWT filter plus RBAC |

---

## 2. Core concepts in depth

### 2.1 Filter chain architecture

```
Servlet container
 └─ DelegatingFilterProxy ("springSecurityFilterChain")
     └─ FilterChainProxy
         ├─ SecurityFilterChain @Order(1) securityMatcher("/oauth2-api/**")
         ├─ SecurityFilterChain @Order(2) securityMatcher("/api/mtls/**")
         └─ SecurityFilterChain @Order(3) (any request)
            [DisableEncodeUrl, SecurityContextHolderFilter, HeaderWriter, Logout,
             JwtAuthenticationFilter (ours, before UsernamePasswordAuthenticationFilter),
             RequestCacheAware, AnonymousAuthentication, ExceptionTranslationFilter, AuthorizationFilter]
```

- **Only the first matching chain runs.** Specific matchers get a low `@Order`. The catch-all goes last.
- **`ExceptionTranslationFilter`** turns `AuthenticationException` into the `AuthenticationEntryPoint` (401), and `AccessDeniedException` into the `AccessDeniedHandler` (403).
- **`HttpStatusEntryPoint(UNAUTHORIZED)`** makes APIs return 401 instead of redirecting to a login page (`missingTokenIs401NotRedirect`).
- **`SecurityContextHolder`** is thread-local by default. Contexts do not flow to `@Async` threads unless you use `DelegatingSecurityContextExecutor`.

### 2.2 Authentication building blocks

| Type | Role |
|---|---|
| `Authentication` | Principal, credentials and authorities, plus an `authenticated` flag |
| `AuthenticationManager` / `ProviderManager` | Delegates to `AuthenticationProvider`s |
| `UserDetailsService` | Loads a user by username (DB, LDAP, in-memory) |
| `PasswordEncoder` | One-way hashing. `DelegatingPasswordEncoder` stores `{bcrypt}$2a$...` |
| `GrantedAuthority` | A string such as `ROLE_ADMIN` or `SCOPE_payments:read` |

### 2.3 JWT, hand-rolled (`JwtService`, `JwtAuthenticationFilter`)

- **Signing.** HS256 via JJWT 0.12: `Jwts.builder().subject(...).claim("roles", ...).id(jti).issuer(...).expiration(...).signWith(key)`.
- **Verification.** `Jwts.parser().verifyWith(key).requireIssuer(iss).clockSkewSeconds(30).clock(clock::instant)`.
- **Filter.** Read `Authorization: Bearer x` and verify. On success, build a `UsernamePasswordAuthenticationToken` with authorities and set the `SecurityContext`. On failure, clear the context and let the entry point return 401.
- **Key handling.** The key comes from `FINTECH_JWT_SECRET`. If it is absent, `JwtKeyConfig` generates an ephemeral key, so tokens die on restart. That is acceptable for a demo and makes accidentally shipping a hard-coded key impossible.

The tests prove each rejection path:

| Test | Rejected because |
|---|---|
| `expiredTokenIsRejectedBeyondClockSkew` | Expired beyond the 30 s skew |
| `tamperedPayloadFailsSignature` | Payload changed after signing |
| `tokenFromAnotherKeyIsRejected` | Signed with a different key |
| `wrongIssuerIsRejected` | Issuer does not match |

### 2.4 OAuth2 resource server (`/oauth2-api/**`)

- `oauth2ResourceServer(o -> o.jwt(...))` adds `BearerTokenAuthenticationFilter`, which uses a `JwtDecoder`.
- In production, `NimbusJwtDecoder.withJwkSetUri(issuer + "/.well-known/jwks.json")` fetches public keys, caches them and selects one by `kid`. Here it shares the HS256 key so tests are self-contained.
- `JwtAuthenticationConverter` maps the `scope` claim to `SCOPE_x` (default behaviour) and the custom `roles` claim to `ROLE_x`.
- Without a token, the response is 401 with `WWW-Authenticate: Bearer` (`noTokenIs401WithWwwAuthenticate`).
- Tests use `jwt().authorities(...)` from `spring-security-test` to skip real decoding (`jwtPostProcessorForFastTests`).

### 2.5 Authorisation

**URL level** (in `apiChain`):

```java
.requestMatchers("/api/public/**", "/actuator/health/**").permitAll()
.requestMatchers("/api/admin/**").hasRole("ADMIN")
.requestMatchers("/api/payments/**").hasAnyRole("TELLER", "ADMIN")
.anyRequest().authenticated()
```

Rules are evaluated top-down and the first match wins, so put specific rules first.

**Method level** (`@EnableMethodSecurity`, in `AccountService`):

```java
@PreAuthorize("#owner == authentication.name or hasRole('ADMIN')")
public Balance balanceOf(String owner) { ... }
```

- `#owner` resolves because javac runs with `-parameters`.
- This is an **object-level** check, preventing IDOR (Insecure Direct Object Reference), the classic fintech bug where user A reads account B by changing an id.
- Method security uses AOP proxies, so self-invocation bypasses it (see module 04).

### 2.6 mTLS (`MtlsTest`, `TestCertificates`)

- BouncyCastle generates a CA, a server cert and a client cert (`CN=settlement-service`) **at test time**. Nothing is committed.
- Tomcat is configured with `server.ssl.client-auth=need` and a trust store containing the CA.
- The TLS handshake validates the chain before any servlet code runs. The test cases cover this:
  - `trustedClientCertificateIsAuthenticatedByCn`
  - `noClientCertificateFailsHandshake`
  - `certificateFromUnknownCaFailsHandshake`
- `x509().subjectPrincipalRegex("CN=(.*?)(?:,|$)")` extracts the username. The `UserDetailsService` gives it `ROLE_SERVICE`.
- In real deployments, mTLS usually terminates at a service mesh (Istio, Linkerd), which issues SPIFFE identities. The app reads a forwarded identity header, and trusts it only from the sidecar.

### 2.7 Password storage

- `PasswordEncoderFactories.createDelegatingPasswordEncoder()` produces `{bcrypt}` hashes. The prefix lets you migrate to argon2 later. `upgradeEncoding()` triggers a rehash on the next successful login.
- `AuthController` login avoids user enumeration: it gives the same response, and the same work factor, for an unknown user and a wrong password.

---

## 3. Code map

| File | Concept | Tests |
|---|---|---|
| `p02_config/SecurityConfig` | 3 ordered chains, method security, encoder, users | `RbacTest`, `OAuth2ResourceServerTest`, `MtlsTest` |
| `p01_jwt/JwtService` | Issue and verify, skew, issuer, `jti` | `JwtServiceTest` (5) |
| `p01_jwt/JwtAuthenticationFilter` | `OncePerRequestFilter` that populates the context | `garbageTokenIs401`, `tellerCanReadPaymentsButNotAdmin` |
| `p01_jwt/JwtKeyConfig`, `JwtProperties` | Key from env var, ephemeral fallback | (startup) |
| `p03_service/AccountService` | `@PreAuthorize` ownership | `methodSecurityOwnershipCheck`, `freezeRequiresAdminAtMethodLevel` |
| `p04_api/AuthController` | Login, token issuance | `loginIssuesTokenAndRejectsBadPassword` |
| `test/.../TestCertificates` | BouncyCastle PKI at test time | `MtlsTest` |

---

## 4. Pitfalls

0. **Securing the ERROR dispatch (a bug found and fixed here).** Spring Security 6 authorises every dispatcher type. When the catch-all chain required authentication for the forward to `/error`, a 404 or a malformed login body reached clients as **401**. The fix is `.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()`: the error page only renders a status that was already decided. MockMvc never performs that dispatch, so `ErrorDispatchTest` uses a real port.
1. **`alg: none` or algorithm confusion.** An attacker signs with HS256 using your RSA *public* key as the HMAC secret. Always pin the expected algorithm and key type.
2. **No `exp`, or 24 h access tokens.** Use 5–15 minutes, with refresh tokens that rotate and are detected on reuse.
3. **Tokens in `localStorage`.** XSS steals them. For browsers, use a BFF with an HttpOnly, SameSite cookie session.
4. **Sensitive data in claims.** JWTs are base64, not encrypted.
5. **Disabling CSRF with cookie authentication.** CSRF protection is only safe to drop when credentials are not sent automatically (`Authorization` header).
6. **Rule ordering.** `.anyRequest().authenticated()` before a specific rule makes the specific rule dead code. Spring 6 throws on some misorderings.
7. **Missing object-level checks.** URL RBAC says a teller may read payments. It does not say *which* payments.
8. **Logging tokens.** Mask `Authorization` headers in access logs and traces.

---

## 5. Interview Q&A

### Fundamentals

**Q1. Authentication vs authorisation?**
Authentication establishes identity (who). Authorisation decides access (what). A 401 means unauthenticated. A 403 means authenticated but forbidden.

**Q2. How does a request reach Spring Security?**
1. The servlet container calls `DelegatingFilterProxy`.
2. It hands off to the `FilterChainProxy` bean.
3. `FilterChainProxy` picks the first `SecurityFilterChain` whose matcher fits.
4. That chain's filters run in order before `DispatcherServlet`.

**Q3. `hasRole('ADMIN')` vs `hasAuthority('ROLE_ADMIN')`?**
They are equivalent. `hasRole` adds the `ROLE_` prefix. Scopes are authorities without the role prefix: `hasAuthority('SCOPE_payments:read')`.

**Q4. Why is CSRF disabled here?**
All chains are stateless and authenticate with an `Authorization` header or a client certificate. Browsers never attach these automatically, so there is nothing to forge. With session cookies, CSRF must stay on.

**Q5. What is a JWT, and what are its parts?**
`header.payload.signature`, each base64url-encoded. The header holds `alg` and `kid`. The payload holds claims: `sub`, `iss`, `aud`, `exp`, `iat`, `nbf`, `jti` and custom ones. The signature covers header and payload. It is signed (JWS), not encrypted, unless you use JWE.

**Q6. How should passwords be stored?**
With an adaptive one-way hash: bcrypt, scrypt or argon2, each with a salt and a work factor. Never encryption, and never plain SHA-256. `DelegatingPasswordEncoder` allows algorithm migration.

### Intermediate

**Q7. HS256 vs RS256/ES256?**
- **HS256** uses a shared secret, so every verifier can also mint tokens. Use it only inside one trust boundary.
- **RS256/ES256** sign with a private key held only by the IdP, and services verify with a public JWKS.
- Key rotation works through `kid`. ES256 gives smaller signatures and is faster to sign.

**Q8. How do you revoke a JWT?**
You cannot un-sign one. Keep access tokens short, and keep a denylist of `jti` in Redis with TTL equal to the remaining lifetime, checked in the filter. Rotate the signing key for a mass revocation. Opaque tokens with introspection give instant revocation at the cost of a network hop.

**Q9. OAuth2 flows: which do you use when?**
- **Authorization Code + PKCE:** user-facing apps (web, mobile, SPA via a BFF).
- **Client Credentials:** service to service.
- **Device Code:** TVs and CLIs.
- **Token Exchange (RFC 8693):** delegation between services.

Implicit and Resource Owner Password are deprecated (OAuth 2.1).

**Q10. What does a resource server check on a JWT?**
- The signature, with the key selected by `kid` from the cached JWKS.
- `exp` and `nbf`, with clock skew.
- `iss`, and `aud`, which you should validate so another API's tokens are rejected.
- Then authorities are mapped from the scope or role claims.

**Q11. How does method security work internally?**
`@EnableMethodSecurity` registers `AuthorizationManagerBeforeMethodInterceptor` (for `@PreAuthorize`) and `AfterMethodInterceptor` (for `@PostAuthorize`/`@PostFilter`) as AOP advisors. The bean is proxied, and SpEL is evaluated with `authentication`, method arguments (thanks to `-parameters`) and `returnObject` available. Self-invocation bypasses the proxy.

**Q12. How do you test secured endpoints?**
- `@WithMockUser(roles = "TELLER")` for unit-style tests that skip the filter.
- `jwt()` or `opaqueToken()` post-processors for resource servers.
- Real tokens through the real filter for integration tests (`RbacTest` does both).
- A real TLS handshake for mTLS (`MtlsTest`).

### Senior

**Q13. Design authentication for a mobile banking app plus internal microservices.**
- The mobile app uses Authorization Code + PKCE against the IdP (Keycloak, Auth0, Cognito).
- The BFF holds tokens server-side and gives the app a session cookie, or the app keeps tokens in the secure enclave.
- Access tokens last about 10 minutes. Refresh tokens rotate, and reuse is detected.
- Step-up authentication (MFA, SCA under PSD2) is required for payments above a threshold, carried as an `acr` claim.
- Services authenticate to each other with mTLS through the mesh, plus Client Credentials or Token Exchange tokens carrying the end user (`act` claim) for audit.
- Every service is a resource server that validates `aud`.

**Q14. Where should authorisation decisions live in a microservice architecture?**
- **Coarse checks** at the gateway: authenticated, correct audience, rate limits.
- **Fine-grained, object-level checks** in the owning service, which knows ownership.
- For complex policies, use a policy engine (OPA/Rego, Cedar), called locally as a sidecar or library for latency.
- Never trust upstream claims you did not verify.

**Q15. What is PSD2 Strong Customer Authentication, and how does it affect API design?**
SCA requires two of knowledge, possession and inherence. Payments need *dynamic linking*: the authentication code is bound to the amount and payee. APIs expose an SCA challenge flow (a 401 with a challenge, then a confirm step), store exemptions (low value, trusted beneficiary), and audit every decision.

**Q16. How do you rotate signing keys without downtime?**
1. Publish the new key in the JWKS alongside the old one.
2. Wait at least the JWKS cache TTL.
3. Start signing with the new `kid`.
4. Wait at least the token TTL.
5. Remove the old key.

Verifiers select by `kid` throughout, so tokens signed with either key stay valid during the overlap.

### Scenario

**Q17. A pentest finds that `/api/accounts/{id}` returns other users' accounts. What happened, and how do you fix it?**
It is an IDOR. The URL rule only checked the role. The fix:
- Add an ownership check: `@PreAuthorize("#owner == authentication.name or hasRole('ADMIN')")`, or a query scoped by the principal (`findByIdAndOwner`).
- Return 404 rather than 403 to avoid confirming that the resource exists.
- Add a regression test.
- Audit the logs for past abuse.

**Q18. Users report random 401s after a deploy.**
Check these causes:
- **Signing key rotated without overlap.** Tokens signed with the old key are rejected.
- **Clock drift between nodes.** Add skew tolerance and fix NTP.
- **Ephemeral key fallback.** Each pod generated its own key, as `JwtKeyConfig` would if `FINTECH_JWT_SECRET` was missing.
- **JWKS endpoint unreachable** and the cache expired.

**Q19. How do you safely let the settlement service call the ledger?**
- mTLS with a workload identity: SPIFFE ID or the cert CN, mapped to `ROLE_SERVICE`.
- Plus a scoped token if a user context is needed.
- Least-privilege endpoints, network policies, and an audit of the calling identity on every posting.

---

## 6. Hands-on drills

1. Add an `aud` claim to `JwtService` and require it in the resource server decoder. Write the failing test first.
2. Implement a `jti` denylist (an in-memory map with expiry) and a `/api/auth/logout` endpoint.
3. Change `subjectPrincipalRegex` to read the `OU` field and explain what breaks.
4. Swap the order of chains 2 and 3 and predict which tests fail.
