package ie.teodor.fplscout.config;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Serves the website, which the Docker build puts into {@code static/}. Without it only the API works. */
@Configuration
public class WebsiteConfig implements WebMvcConfigurer {

    /** The browser shows the right page by itself, but on a reload it asks the server for its address. */
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        for (String page : new String[]{"/", "/players/{code}", "/track-record", "/about"}) {
            registry.addViewController(page).setViewName("forward:/index.html");
        }
    }

    /** The build puts a hash of the content into these file names, so a file never changes. */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/**").addResourceLocations("classpath:/static/assets/")
                .setCacheControl(CacheControl.maxAge(365, TimeUnit.DAYS).cachePublic().immutable());
    }

    @Bean
    OncePerRequestFilter securityHeaders(
            @Value("${fplscout.web.content-security-policy}") String contentSecurityPolicy) {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                    FilterChain chain) throws ServletException, IOException {
                response.setHeader("Content-Security-Policy", contentSecurityPolicy);
                response.setHeader("X-Content-Type-Options", "nosniff");
                response.setHeader("X-Frame-Options", "DENY");
                response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
                response.setHeader("Permissions-Policy", "camera=(), geolocation=(), microphone=()");
                // Ask again each time, so that a removed player or an old page doesn't stay in a browser.
                response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
                chain.doFilter(request, response);
            }
        };
    }
}
