package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.dto.WorkerJobPostingsResponse;
import com.wonday.farm.job.exception.WorkerJobPostingErrorHandler;
import com.wonday.farm.job.service.WorkerJobPostingQueryService;
import java.net.URI;
import java.net.http.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import org.apache.catalina.startup.Tomcat;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.*;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.method.support.*;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.*;

// Real loopback HTTP/embedded Tomcat transport only: no application bootstrap, DB, Flyway or Security filter chain.
// Integration-tagged; compilation is allowed, execution requires separate authorization.
@Tag("integration")
class JobSearchRequestSizeHttpTest {
    @TempDir Path directory;
    private Tomcat tomcat;
    private AnnotationConfigWebApplicationContext spring;
    private String base;
    @BeforeEach void start() throws Exception {
        tomcat = new Tomcat(); tomcat.setBaseDir(directory.toString()); tomcat.setPort(0);
        tomcat.getConnector().setProperty("maxHttpRequestHeaderSize", "8192");
        var context = tomcat.addContext("", directory.toString());
        spring = new AnnotationConfigWebApplicationContext(); spring.register(Web.class);
        var servlet = Tomcat.addServlet(context, "mvc", new DispatcherServlet(spring)); servlet.setLoadOnStartup(1);
        context.addServletMappingDecoded("/", "mvc"); tomcat.start();
        base = "http://127.0.0.1:" + tomcat.getConnector().getLocalPort();
    }
    @AfterEach void stop() throws Exception {
        if (tomcat != null) { try { tomcat.stop(); } finally { tomcat.destroy(); } }
        if (spring != null) spring.close();
    }
    private static String query(int extra) {
        String prefix = "/api/farm/job-postings?page=2147483647&size=100";
        int count = (4096 - prefix.length() - 4) / 17;
        int words = 4096 - prefix.length() - count * 17 - 3;
        var query = new StringBuilder("page=2147483647&size=100");
        for (int i=0;i<count;i++) query.append("&dates=").append(LocalDate.of(2026,1,1).plusDays(i));
        return query.append("&q=").append("a".repeat(words + extra)).toString();
    }
    private HttpResponse<String> get(String query) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(base + "/api/job-postings?" + query))
            .timeout(Duration.ofSeconds(10)).header("Cookie", "FARMSESSION=" + "s".repeat(128)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }
    @Test void largestContractTargetWithSessionHeaderReachesController() throws Exception {
        assertThat(("/api/farm/job-postings?" + query(0)).length()).isEqualTo(4096);
        assertThat(get(query(0)).statusCode()).isEqualTo(200);
        verify(spring.getBean(WorkerJobPostingQueryService.class)).list(eq(5L), eq(Integer.MAX_VALUE), eq(100), any());
    }
    @Test void oneByteOverflowReturnsApplicationErrorWithoutQuerying() throws Exception {
        var response = get(query(1));
        assertThat(response.statusCode()).isEqualTo(400); assertThat(response.body()).contains("INVALID_SEARCH");
        verifyNoInteractions(spring.getBean(WorkerJobPostingQueryService.class));
    }
    @Configuration(proxyBeanMethods=false) @EnableWebMvc
    static class Web implements WebMvcConfigurer {
        @Bean WorkerJobPostingQueryService service() {
            var service = mock(WorkerJobPostingQueryService.class);
            when(service.list(anyLong(),anyInt(),anyInt(),any())).thenReturn(new WorkerJobPostingsResponse(List.of(),0,20,false));
            return service;
        }
        @Bean WorkerJobPostingApi api(WorkerJobPostingQueryService service) { return new WorkerJobPostingApi(service); }
        @Bean WorkerJobPostingErrorHandler advice() { return new WorkerJobPostingErrorHandler(); }
        @Override public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new HandlerMethodArgumentResolver() {
                public boolean supportsParameter(MethodParameter p) { return p.getParameterType() == FarmPrincipal.class; }
                public Object resolveArgument(MethodParameter p, ModelAndViewContainer m, NativeWebRequest r, WebDataBinderFactory b) {
                    var principal = mock(FarmPrincipal.class); when(principal.memberId()).thenReturn(5L); return principal;
                }
            });
        }
    }
}
