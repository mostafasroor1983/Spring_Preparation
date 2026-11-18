package com.fintech.security.api;

import com.fintech.security.config.SecurityConfig;
import com.fintech.security.jwt.JwtService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/public/auth")
public class AuthController {

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {}
    public record TokenResponse(String accessToken, String tokenType) {}

    private final UserDetailsService users;
    private final PasswordEncoder encoder;
    private final JwtService jwtService;

    public AuthController(UserDetailsService users, PasswordEncoder encoder, JwtService jwtService) {
        this.users = users;
        this.encoder = encoder;
        this.jwtService = jwtService;
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest req) {
        try {
            UserDetails user = users.loadUserByUsername(req.username());
            if (!encoder.matches(req.password(), user.getPassword())) {
                throw unauthorized();
            }
            return new TokenResponse(jwtService.issue(user.getUsername(), SecurityConfig.rolesOf(user)), "Bearer");
        } catch (UsernameNotFoundException e) {
            encoder.encode(req.password()); // constant-ish time: do not reveal which usernames exist
            throw unauthorized();
        }
    }

    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Bad credentials");
    }
}
