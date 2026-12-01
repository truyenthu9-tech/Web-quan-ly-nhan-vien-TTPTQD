package vn.ptqd.project;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.filter.OncePerRequestFilter;

record Actor(UUID id,String role) {
    static Actor current() { return (Actor) SecurityContextHolder.getContext().getAuthentication().getPrincipal(); }
    void requireRole(String expected) { ApiFailure.require(expected.equals(role),403,"FORBIDDEN"); }
    UUID scope(UUID employee) {
        if ("DIRECTOR".equals(role)) {
            ApiFailure.require(employee!=null,400,"EMPLOYEE_REQUIRED");
            return employee;
        }
        requireRole("EMPLOYEE");
        ApiFailure.require(employee==null || employee.equals(id),403,"FORBIDDEN");
        return id;
    }
}

@Configuration
class Access {
    @Bean SecurityFilterChain projectSecurity(HttpSecurity http, IdentityClient client, ObjectMapper json,
            @Value("${ptqd.drs-key}") String drs, @Value("${ptqd.auth-key}") String auth) throws Exception {
        return http.csrf(c->c.disable()).formLogin(c->c.disable()).httpBasic(c->c.disable())
            .sessionManagement(c->c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(c->c.requestMatchers("/actuator/health").permitAll().anyRequest().authenticated())
            .addFilterBefore(new OncePerRequestFilter() {
                protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain) throws IOException,ServletException {
                    String rid=req.getHeader("X-Request-Id");
                    if (rid==null || !rid.matches("[a-zA-Z0-9_-]{1,80}")) rid=UUID.randomUUID().toString();
                    req.setAttribute("requestId",rid);
                    res.setHeader("X-Request-Id",rid);
                    if (req.getRequestURI().equals("/actuator/health")) { chain.doFilter(req,res); return; }
                    try {
                        Actor actor;
                        String path=req.getRequestURI();
                        if(path.startsWith("/internal/v1/")) {
                            boolean activeWork=path.matches("/internal/v1/employees/[^/]+/(active-work|deactivation-check)");
                            String key=activeWork?auth:drs;
                            String supplied=req.getHeader("X-Service-Key");
                            ApiFailure.require(!key.isBlank() && supplied!=null &&
                                (activeWork?"auth":"drs").equals(req.getHeader("X-Service-Name")) &&
                                MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)),403,"INVALID_SERVICE");
                            actor=new Actor(null,activeWork?"AUTH":"DRS");
                        } else {
                            actor=client.user(req.getHeader("Authorization"),rid);
                        }
                        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor,null,List.of(new SimpleGrantedAuthority(actor.role()))));
                        chain.doFilter(req,res);
                    } catch(ApiFailure ex) {
                        res.setStatus(ex.status); res.setContentType("application/json;charset=UTF-8");
                        json.writeValue(res.getOutputStream(),ErrorHandler.body(ex.code,rid));
                    } finally { SecurityContextHolder.clearContext(); }
                }
            }, AnonymousAuthenticationFilter.class).build();
    }
}

@Component
class IdentityClient {
    private final RestClient client;
    IdentityClient(@Value("${ptqd.auth-url}") String url,@Value("${ptqd.project-key}") String key) {
        var http=java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var factory=new JdkClientHttpRequestFactory(http); factory.setReadTimeout(Duration.ofSeconds(4));
        client=RestClient.builder().baseUrl(url).requestFactory(factory).defaultHeader("X-Service-Name","project").defaultHeader("X-Service-Key",key).build();
    }
    record Verified(UUID accountId,String role,boolean active,boolean sessionValid) {}
    Actor user(String authorization,String rid) {
        ApiFailure.require(authorization!=null && authorization.startsWith("Bearer "),401,"UNAUTHENTICATED");
        Verified result=verify(Map.of("token",authorization.substring(7)),rid);
        ApiFailure.require(result.active && result.sessionValid,401,"INVALID_SESSION");
        return new Actor(result.accountId,result.role);
    }
    void employee(UUID id,String rid) {
        var result=verify(Map.of("accountId",id),rid);
        ApiFailure.require(result.active && id.equals(result.accountId) && "EMPLOYEE".equals(result.role),403,"INACTIVE_EMPLOYEE");
    }
    private Verified verify(Map<String,?> req,String rid) {
        try {
            Verified result=client.post().uri("/internal/v1/auth/verify").header("X-Request-Id",rid).body(req).retrieve().body(Verified.class);
            ApiFailure.require(result!=null && result.accountId!=null,503,"AUTH_UNAVAILABLE");
            return result;
        } catch(RestClientResponseException e) {
            throw new ApiFailure(e.getStatusCode().is4xxClientError()?401:503,"AUTH_VERIFICATION_FAILED");
        } catch(RestClientException e) { throw new ApiFailure(503,"AUTH_UNAVAILABLE"); }
    }
}
