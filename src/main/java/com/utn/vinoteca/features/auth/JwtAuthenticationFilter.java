package com.utn.vinoteca.features.auth;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtService jwtService;
    private final RequestAuthenticationService requestAuthenticationService;
    private final RestAuthenticationEntryPoint authenticationEntryPoint;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getServletPath().startsWith("/api/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws
            ServletException, IOException {
        final String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer "))
        {
            filterChain.doFilter(request, response);
            return;
        }
        final String jwt = authHeader.substring(7);
        try {
            final String username = jwtService.extractUsername(jwt);
            Authentication authentication =
                    SecurityContextHolder.getContext().getAuthentication();
            if (username != null && authentication == null){
                // El token identifica al usuario; el estado de la cuenta y
                // los permisos se leen de la base (una consulta), para que
                // una baja o un cambio de rol apliquen de inmediato.
                UserDetails currentUser =
                        requestAuthenticationService.loadActiveUser(username);
                UsernamePasswordAuthenticationToken authToken = new
                        UsernamePasswordAuthenticationToken(
                        username,
                        null,
                        currentUser.getAuthorities()
                );
                authToken.setDetails(new
                        WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authToken);
            }
        } catch (JwtException e) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.getWriter().write(String.format(
                    "{\"error\":\"Token JWT invalido o expirado\",\"status\":%d,\"path\":\"%s\"}",
                    HttpServletResponse.SC_UNAUTHORIZED,
                    request.getRequestURI()));
            response.getWriter().flush();
            return;
        } catch (AuthenticationException e) {
            // Token valido pero la cuenta ya no puede operar (deshabilitada o
            // eliminada): mismo 401 que emite el resto de la aplicacion.
            SecurityContextHolder.clearContext();
            authenticationEntryPoint.commence(request, response, e);
            return;
        }
        filterChain.doFilter(request, response);
    }
}
