package vn.ptqd.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
class Security {
    static Map<String,Object> body(String id, String code, String message){
        return Map.of("code",code,"message",message,"fieldErrors",Map.of(),"requestId",id);
    }
    @Bean SecurityFilterChain filters(HttpSecurity http, Sessions sessions, ObjectMapper json, Environment env) throws Exception {
        var keys=new HashMap<String,String>();
        for(String service: List.of("gateway","project","drs")){
            String key=env.getRequiredProperty(service.toUpperCase(Locale.ROOT)+"_SERVICE_KEY");
            if(key.length()<32 || keys.containsValue(key)) throw new IllegalArgumentException("Internal identities require independent secrets");
            keys.put(service,key);
        }
        var filter=new OncePerRequestFilter(){
            @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain) throws IOException,ServletException {
                String rid=req.getHeader("X-Request-Id");
                if(rid==null || !rid.matches("[a-zA-Z0-9._-]{1,64}")) rid=UUID.randomUUID().toString();
                req.setAttribute("requestId",rid);
                res.setHeader("X-Request-Id",rid);
                try {
                    var path=req.getRequestURI();
                    if(path.startsWith("/internal/v1/")){
                        String caller=req.getHeader("X-Service-Name");
                        String supplied=req.getHeader("X-Service-Key"), expected=keys.get(caller);
                        if(expected==null || supplied==null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8))) throw Fault.denied();
                        authenticate(caller,"SVC_"+caller);
                    }else if(path.startsWith("/api/v1/") && !Set.of("/api/v1/auth/login","/api/v1/auth/refresh").contains(path)){
                        String authorization=req.getHeader("Authorization");
                        if(authorization==null || !authorization.startsWith("Bearer ")) throw Fault.unauthorized();
                        var actor=sessions.verify(authorization.substring(7));
                        authenticate(actor,actor.role());
                    }
                }catch(Fault f){write(res,rid,f);return;}
                catch(DataAccessException unavailable){write(res,rid,new Fault(503,"AUTH_UNAVAILABLE","Tạm thời không thể kiểm tra phiên."));return;}
                chain.doFilter(req,res);
            }
            void authenticate(Object principal,String role){
                SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal,null,List.of(new SimpleGrantedAuthority(role))));
            }
            void write(HttpServletResponse res,String id,Fault f)throws IOException {
                res.setStatus(f.status);res.setContentType("application/json;charset=UTF-8");
                json.writeValue(res.getOutputStream(),body(id,f.code,f.getMessage()));
            }
        };
        return http.csrf(c->c.disable()).sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(r->r.requestMatchers("/actuator/health","/api/v1/auth/login","/api/v1/auth/refresh").permitAll()
                .requestMatchers("/internal/v1/auth/verify").hasAnyAuthority("SVC_gateway","SVC_project","SVC_drs")
                .requestMatchers("/internal/v1/accounts/directors").hasAuthority("SVC_drs")
                .requestMatchers("/internal/v1/accounts/employee-names").hasAuthority("SVC_drs")
                .requestMatchers("/api/v1/auth/logout","/api/v1/accounts/me","/api/v1/accounts/me/password").authenticated()
                .requestMatchers("/api/v1/accounts/employees").hasAnyAuthority("EMPLOYEE","DIRECTOR")
                .requestMatchers("/api/v1/accounts","/api/v1/accounts/**").hasAnyAuthority("DIRECTOR","ADMIN").anyRequest().denyAll())
            .exceptionHandling(h->h.accessDeniedHandler((req,res,e)->filter.write(res,(String)req.getAttribute("requestId"),Fault.denied()))
                .authenticationEntryPoint((req,res,e)->filter.write(res,(String)req.getAttribute("requestId"),Fault.unauthorized())))
            .addFilterBefore(filter,UsernamePasswordAuthenticationFilter.class).build();
    }
}
