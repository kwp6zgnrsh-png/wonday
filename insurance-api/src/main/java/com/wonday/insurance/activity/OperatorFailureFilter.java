package com.wonday.insurance.activity;

import com.wonday.insurance.member.MemberPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** No raw paths, query strings, input, response bodies, exception messages or identities are stored. */
@Component
public class OperatorFailureFilter extends OncePerRequestFilter {
    private final OperatorFailureWriter writer;
    public OperatorFailureFilter(OperatorFailureWriter writer) { this.writer=writer; }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
        var auth=SecurityContextHolder.getContext().getAuthentication();
        var operation=operation(request.getMethod(),request.getRequestURI());
        if(operation==null || auth==null || !(auth.getPrincipal() instanceof MemberPrincipal)) { chain.doFilter(request,response);return; }
        long start=System.nanoTime(); boolean thrown=false;
        try { chain.doFilter(request,response); }
        catch(ServletException|IOException|RuntimeException error) { thrown=true;throw error; }
        finally {
            int status=thrown?500:response.getStatus();
            if(status>=400) {
                try { writer.record(operation.action(),operation.type(),operation.id(),status,
                    (System.nanoTime()-start)/1_000_000,operation.path()); }
                catch(RuntimeException ignored) { org.slf4j.LoggerFactory.getLogger(getClass()).warn("Operational log storage unavailable"); }
            }
        }
    }
    record Operation(String action,String type,Long id,String path) {}
    static Operation operation(String method,String path) {
        if(path.equals("/api/platform/link") && (method.equals("POST") || method.equals("GET")))return new Operation("PLATFORM_LINK_REQUEST","LINK",null,"/api/platform/link");
        if(!method.equals("POST"))return null;
        if(path.equals("/api/contracts"))return new Operation("CONTRACT_REQUEST","CONTRACT",null,"/api/contracts");
        if(path.equals("/api/admin/claims/intake-batches"))return new Operation("CANCELLATION_BATCH_REQUEST",null,null,path);
        if(path.equals("/api/admin/weather/batches"))return new Operation("WEATHER_BATCH_REQUEST",null,null,path);
        var match=java.util.regex.Pattern.compile("/api/admin/claims/([1-9][0-9]{0,17})/(hold|resume|approve|reject|assessment-requests)").matcher(path);
        if(match.matches())return new Operation("CLAIM_REQUEST","CLAIM",Long.valueOf(match.group(1)),"/api/admin/claims/{id}/"+match.group(2));
        return null;
    }
}
