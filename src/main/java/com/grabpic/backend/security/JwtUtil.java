package com.grabpic.backend.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Date;

@Component
public class JwtUtil {

    @Value("${app.jwt.secret}")
    private String secret;

    @Value("${app.jwt.expiration-ms}")
    private long expirationMs;

    private Key getSigningKey() {
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(secret);
        } catch (Exception e) {
            keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        }

        // Guarantee at least 256 bits (32 bytes) for HMAC-SHA
        if (keyBytes.length < 32) {
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                keyBytes = md.digest(secret.getBytes(StandardCharsets.UTF_8));
            } catch (Exception ex) {
                byte[] padded = new byte[32];
                System.arraycopy(keyBytes, 0, padded, 0, Math.min(keyBytes.length, 32));
                keyBytes = padded;
            }
        }

        return Keys.hmacShaKeyFor(keyBytes);
    }

    public String generateToken(String email, String role) {
        return Jwts.builder()
                .setSubject(email)
                .claim("role", role)
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + expirationMs))
                .signWith(getSigningKey(), SignatureAlgorithm.HS256)
                .compact();
    }

    public String extractEmail(String token) {
        return parseClaims(token).getSubject();
    }

    public String extractRole(String token) {
        return parseClaims(token).get("role", String.class);
    }

    public boolean validateToken(String token) {
        try {
            parseClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private static final long PUBLIC_ASSET_TOKEN_EXPIRATION_MS = 24 * 60 * 60 * 1000L; // 24 hours
    private static final String PUBLIC_ASSET_SUBJECT = "public-asset-access";

    public String generatePublicAssetAccessToken(String publicToken, Long assetId) {
        return Jwts.builder()
                .setSubject(PUBLIC_ASSET_SUBJECT)
                .claim("publicToken", publicToken)
                .claim("assetId", assetId)
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + PUBLIC_ASSET_TOKEN_EXPIRATION_MS))
                .signWith(getSigningKey(), SignatureAlgorithm.HS256)
                .compact();
    }

    public boolean validatePublicAssetAccessToken(String token, String publicToken, Long assetId) {
        if (token == null || token.isBlank() || publicToken == null || assetId == null) {
            return false;
        }
        try {
            Claims claims = parseClaims(token);
            if (!PUBLIC_ASSET_SUBJECT.equals(claims.getSubject())) {
                return false;
            }
            String tokenPublicToken = claims.get("publicToken", String.class);
            Number tokenAssetId = claims.get("assetId", Number.class);
            return publicToken.equals(tokenPublicToken)
                    && tokenAssetId != null
                    && assetId.equals(tokenAssetId.longValue());
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Claims parseClaims(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(getSigningKey())
                .build()
                .parseClaimsJws(token)
                .getBody();
    }
}