package nwltech.crm.backendjava.modules.identity.infrastructure;

import java.io.IOException;
import java.util.List;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import nwltech.crm.backendjava.modules.identity.application.AuthService;
import nwltech.crm.backendjava.shared.web.CrmException;

final class JwtAuthenticationFilter extends OncePerRequestFilter{
    private final AuthService auth;
    JwtAuthenticationFilter(AuthService auth){this.auth=auth;}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException{
        String token=RequestIdentity.readToken(request);
        if(token!=null){
            try{
                var account=auth.authenticateToken(token);var context=SecurityContextHolder.createEmptyContext();
                context.setAuthentication(new UsernamePasswordAuthenticationToken(account,null,List.of(new SimpleGrantedAuthority("ROLE_"+account.role().toUpperCase(java.util.Locale.ROOT)))));
                SecurityContextHolder.setContext(context);
            }catch(CrmException e){SecurityContextHolder.clearContext();}
        }
        try{chain.doFilter(request,response);}finally{SecurityContextHolder.clearContext();}
    }
}


