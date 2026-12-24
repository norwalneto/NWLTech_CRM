package nwltech.crm.backendjava.shared.web;


import java.io.IOException;
import java.net.URI;
import java.util.Set;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Profile({"dev","prod"})
public class CrmSecurityFilter extends OncePerRequestFilter {
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException, IOException {
        if ((request.getRequestURI().startsWith("/api/")||request.getRequestURI().startsWith("/revisao/api/"))) response.setHeader("Cache-Control","no-store");
        response.setHeader("X-Content-Type-Options","nosniff");
        // Browser mutations must originate from the same host; server-to-server webhooks are separately signed.
        if (!Set.of("GET","HEAD","OPTIONS").contains(request.getMethod()) &&
          !request.getRequestURI().contains("/webhook")) {
            String origin=request.getHeader("Origin");
            String site=request.getHeader("Sec-Fetch-Site");
            boolean incorrect="cross-site".equalsIgnoreCase(site);
            if (origin!=null) {
                try {
                    URI parsed=URI.create(origin);
                    int port=parsed.getPort()==-1 ? ("https".equalsIgnoreCase(parsed.getScheme())?443:80):parsed.getPort();
                    incorrect |= parsed.getHost()==null || !parsed.getHost().equalsIgnoreCase(request.getServerName())
                        || !request.getScheme().equalsIgnoreCase(parsed.getScheme()) || port!=request.getServerPort();
                } catch (IllegalArgumentException ex) { incorrect=true; }
            }
            if (incorrect) {
                response.setStatus(403); response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"detail\":\"Origem não permitida.\"}"); return;
            }
        }
        chain.doFilter(request,response);
    }
}




