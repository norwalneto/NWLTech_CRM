package nwltech.crm.backendjava.modules.identity.infrastructure;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.*;
import nwltech.crm.backendjava.modules.identity.application.AuthService;

@Configuration
@EnableWebSecurity
@Profile({"dev","prod"})
public class SecurityConfiguration{
    @Bean SecurityFilterChain crmSecurity(HttpSecurity http,AuthService auth,@Value("${crm.cookie.secure:false}")boolean secure)throws Exception{
        CookieCsrfTokenRepository csrf=CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrf.setCookieCustomizer(builder->builder.sameSite("Lax").secure(secure).path("/"));
        CsrfTokenRequestAttributeHandler handler=new CsrfTokenRequestAttributeHandler();
        // Defer no token: the login/options GET prepares Angular's XSRF-TOKEN cookie.
        handler.setCsrfRequestAttributeName(null);
        http.sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .httpBasic(AbstractHttpConfigurer::disable).formLogin(AbstractHttpConfigurer::disable).logout(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .csrf(c->c.csrfTokenRepository(csrf).csrfTokenRequestHandler(handler)
                .ignoringRequestMatchers("/api/mcp/oauth/token","/api/mcp/oauth/resource","/api/dot/v1","/webhook","/api/webhook/**","/api/webhooks/whatsapp/empresas","/revisao/webhook","/api/auth/login","/api/auth/codigo","/api/auth/confirmar","/api/auth/registrar","/revisao/api/auth/login","/revisao/api/auth/codigo","/revisao/api/auth/confirmar","/revisao/api/auth/registrar","/api/empresas/convites/aceitar"))
            .authorizeHttpRequests(r->r
                .requestMatchers(HttpMethod.POST,"/api/dot/v1","/api/mcp/oauth/token","/api/mcp/oauth/resource").permitAll()
                .requestMatchers("/api/empresa/mcp-externos","/api/empresa/mcp-externos/**").hasAnyRole("MASTER","OWNER")
                .requestMatchers("/api/mcp/clients","/api/mcp/clients/**","/api/mcp/consent","/api/mcp/consent/**").hasAnyRole("MASTER","OWNER")
                .requestMatchers("/","/readyz","/webhook","/api/webhook/**","/api/webhooks/whatsapp/empresas","/revisao/webhook").permitAll()
                .requestMatchers("/api/auth/opcoes","/api/auth/login","/api/auth/codigo","/api/auth/confirmar","/api/auth/registrar",
                    "/revisao/api/auth/opcoes","/revisao/api/auth/login","/revisao/api/auth/codigo","/revisao/api/auth/confirmar","/revisao/api/auth/registrar",
                    "/api/empresas/convites/aceitar").permitAll()
                .requestMatchers(HttpMethod.POST,"/api/buscar","/api/empresas/convites").hasRole("MASTER")
                .requestMatchers(HttpMethod.PUT,"/api/empresa/perfil-comercial").hasAnyRole("MASTER","OWNER")
                .requestMatchers("/revisao/api/**").hasRole("REVIEWER")
                .requestMatchers("/api/**").authenticated()
                .anyRequest().denyAll())
            .exceptionHandling(e->e
                .authenticationEntryPoint((req,res,ex)->{res.setStatus(401);res.setContentType("application/json;charset=UTF-8");res.getWriter().write("{\"detail\":\"Sessão inválida ou expirada.\"}");})
                .accessDeniedHandler((req,res,ex)->{res.setStatus(403);res.setContentType("application/json;charset=UTF-8");res.getWriter().write("{\"detail\":\"Ação não permitida ou token de proteção ausente.\"}");}))
            .addFilterBefore(new JwtAuthenticationFilter(auth),UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}



