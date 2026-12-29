package com.opsguard.common.security;

import com.opsguard.common.config.OpsProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;

/**
 * 轻量 JWT 签发与校验工具类（基于 JJWT 0.12.x）
 */
@Component
public class JwtUtil {

    private final OpsProperties opsProperties;

    public JwtUtil(OpsProperties opsProperties) {
        this.opsProperties = opsProperties;
    }

    private SecretKey signingKey() {
        String raw = opsProperties.getSecurity().getJwtSecret();
        byte[] bytes = raw.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("ops.security.jwt-secret 长度必须不少于 32 字节");
        }
        return Keys.hmacShaKeyFor(bytes);
    }

    public String generateToken(LoginUser user) {
        Instant now = Instant.now();
        Instant exp = now.plus(opsProperties.getSecurity().getJwtExpireHours(), ChronoUnit.HOURS);
        return Jwts.builder()
                .subject(String.valueOf(user.getUserId()))
                .claim("username", user.getUsername())
                .claim("realName", user.getRealName())
                .claim("roles", user.getRoles())
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .signWith(signingKey())
                .compact();
    }

    @SuppressWarnings("unchecked")
    public LoginUser parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
        Long userId = Long.parseLong(claims.getSubject());
        String username = claims.get("username", String.class);
        String realName = claims.get("realName", String.class);
        List<String> roles = claims.get("roles", List.class);
        return new LoginUser(userId, username, realName, roles == null ? List.of() : roles);
    }
}
