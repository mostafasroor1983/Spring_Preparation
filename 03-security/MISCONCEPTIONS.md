# 03 Security: Misconceptions and Advanced Topics

> Filter chains, tokens, authorisation and TLS: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "JWTs are encrypted, so claims are private."

**Why it fails.** A standard JWT is **signed** (JWS), not encrypted. Header and payload are base64url: anyone can read them. The signature only proves nobody changed them.

```text
eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhbGljZSIsInJvbGVzIjpbIlRFTExFUiJdfQ.sig
                     └── base64 → {"sub":"alice","roles":["TELLER"]}   readable by anyone
```

**Rule.** Put only identifiers and authorisation data in claims, never PAN, balances or personal data. Use JWE only if you truly must carry secrets.

**Proven by:** `JwtServiceTest.tamperedPayloadFailsSignature` (changing the readable payload breaks the signature)

### M2. "If the signature verifies, the token is good."

**Why it fails.** A valid signature says nothing about *expiry*, *who issued it* or *who it is for*. A token signed by your key for another service, or an expired one, still verifies.

```java
Jwts.parser().verifyWith(key).build().parseSignedClaims(token);       // Wrong: signature only

Jwts.parser().verifyWith(key)
    .requireIssuer("fintech-auth")                                      // Right: who issued it
    .clockSkewSeconds(30).clock(clock::instant)                         // expiry, with bounded skew
    .build().parseSignedClaims(token);
```

**Rule.** Verify signature, `exp`/`nbf` with small skew, `iss` and `aud`. Pin the algorithm.

**Proven by:** `JwtServiceTest.expiredTokenIsRejectedBeyondClockSkew`, `JwtServiceTest.wrongIssuerIsRejected`, `JwtServiceTest.tokenFromAnotherKeyIsRejected`

### M3. "URL rules like `hasRole('TELLER')` protect customer data."

**Why it fails.** A role answers "may tellers call this endpoint?", not "may **this** user see **this** account?". Changing `/accounts/123` to `/accounts/124` is the most common fintech breach: an IDOR (insecure direct object reference).

```java
.requestMatchers("/api/accounts/**").hasRole("CUSTOMER")                 // Wrong: alone, any customer reads any account

@PreAuthorize("#owner == authentication.name or hasRole('ADMIN')")       // Right: object-level ownership
public Balance balanceOf(String owner) { ... }
```

**Rule.** URL rules for coarse access, plus an ownership check per object, either method security or a query scoped by the principal.

**Proven by:** `RbacTest.methodSecurityOwnershipCheck`, `RbacTest.freezeRequiresAdminAtMethodLevel`

### M4. "Errors on public endpoints return their real status."

**Why it fails.** Spring Security 6 authorises **every dispatcher type**, including the internal forward to `/error` that renders the status. If the catch-all chain requires authentication for it, a 404 or a malformed login body reaches the client as **401**. Clients then show "wrong password" for bad JSON. This module shipped that bug. MockMvc never performs the error dispatch, so slice tests could not catch it.

```java
.authorizeHttpRequests(a -> a
    .requestMatchers("/api/public/**").permitAll()
    .anyRequest().authenticated())                       // Wrong: /error needs auth, so every public error is 401

.authorizeHttpRequests(a -> a
    .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()   // Right: renders an already-decided status
    .requestMatchers("/api/public/**").permitAll()
    .anyRequest().authenticated())
```

**Rule.** Permit `DispatcherType.ERROR`, and test error statuses on a real port.

**Proven by:** `ErrorDispatchTest.errorsOnPublicEndpointsKeepTheirRealStatus`, `ErrorDispatchTest.authenticationFailuresAreStill401`

### M5. "401 and 403 are interchangeable."

**Why it fails.** 401 means "I don't know who you are": re-authenticate, refresh the token. 403 means "I know you, and the answer is no": don't retry. Clients that confuse them loop on refresh, or log users out for an authorisation problem.

**Rule.**
- `AuthenticationEntryPoint` produces **401**. For APIs, use `HttpStatusEntryPoint(UNAUTHORIZED)`, not a redirect to a login page.
- `AccessDeniedHandler` produces **403**.

**Proven by:** `RbacTest.missingTokenIs401NotRedirect`, `RbacTest.tellerCanReadPaymentsButNotAdmin`, `OAuth2ResourceServerTest.noTokenIs401WithWwwAuthenticate`

### M6. "`@WithMockUser` proves my security works."

**Why it fails.** `@WithMockUser` places a ready-made `Authentication` in the context and **skips your filters**. Token parsing, signature checks and role mapping are never exercised, so a broken filter still passes.

```java
@WithMockUser(roles = "TELLER") @Test void ok() {...}       // Fine for rule logic, proves nothing about tokens

mvc.perform(get("/api/payments/1")
    .header("Authorization", "Bearer " + jwt.issue("t", List.of("TELLER"))))   // Right for integration: the real filter runs
```

**Rule.** Use `@WithMockUser` or `jwt()` for fast authorisation tests, plus at least one test per chain with a real token or certificate.

**Proven by:** `RbacTest.withMockUserBypassesTheFilterForUnitStyleTests`, `RbacTest.garbageTokenIs401`, `OAuth2ResourceServerTest.jwtPostProcessorForFastTests`

### M7. "Login failures should say whether the user exists."

**Why it fails.** "Unknown user" vs "wrong password" lets attackers enumerate valid usernames, and response *timing* leaks the same thing: a missing user skips the expensive hash.

```java
if (user == null) throw new Unauthorized("no such user");    // Wrong: enumeration

catch (UsernameNotFoundException e) {
    encoder.encode(req.password());                           // Right: burn the same bcrypt cost
    throw unauthorized();                                     // same status, same message
}
```

**Rule.** Return the same response and do similar work for unknown users and bad passwords.

**Proven by:** `RbacTest.loginIssuesTokenAndRejectsBadPassword`

---

## Advanced topics made clear

### A1. Choosing among several filter chains

`FilterChainProxy` walks the `SecurityFilterChain` beans in `@Order` and runs **only the first** whose `securityMatcher` matches:

```
@Order(1) /oauth2-api/**  → resource server (BearerTokenAuthenticationFilter)
@Order(2) /api/mtls/**    → X.509 client certificate
@Order(3) everything else → custom JwtAuthenticationFilter + URL RBAC   (also receives /error dispatches)
```

A catch-all with a low order number shadows everything after it.

### A2. mTLS: where trust is decided

The TLS handshake (in Tomcat, before any servlet code) validates the client certificate chain against the trust store. An unknown CA never reaches Spring. Spring then only **maps** the certificate subject (CN) to a principal and its authorities.

**Proven by:** `MtlsTest.certificateFromUnknownCaFailsHandshake`, `MtlsTest.noClientCertificateFailsHandshake`, `MtlsTest.trustedClientCertificateIsAuthenticatedByCn`

### A3. Revocation of stateless tokens

You cannot "delete" a signed token. You have three options:
1. **Short TTLs** (5–15 min) with rotating refresh tokens.
2. **A denylist of `jti`** (Redis, with TTL equal to the token's remaining life), checked in the filter.
3. **Key rotation** for a mass logout.

Opaque tokens with introspection trade a network hop for instant revocation.

---

## Takeaway

1. JWTs are readable. Verify signature **and** expiry, issuer, audience and algorithm.
2. Roles guard endpoints; ownership checks guard objects. You need both.
3. Permit the ERROR dispatch, and test statuses on a real port.
4. 401 means re-authenticate, 403 means stop. Never redirect an API to a login page.
5. Mock users test rules; real tokens test security.
