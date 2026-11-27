package com.vladio.laundry.web;

import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.domain.AppUser;
import com.vladio.laundry.security.AuthInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;
    private final LaundryProperties props;

    public WebConfig(AuthInterceptor authInterceptor, LaundryProperties props) {
        this.authInterceptor = authInterceptor;
        this.props = props;
    }

    /** When the Mini App page is hosted on GitHub Pages, only that origin may call the API from a browser. */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (props.frontendOrigin().isEmpty()) {
            return;
        }
        registry.addMapping("/api/**")
                .allowedOrigins(props.frontendOrigin())
                .allowedMethods("GET", "POST", "DELETE")
                .allowedHeaders("Authorization", "Content-Type", "ngrok-skip-browser-warning")
                .maxAge(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/monobank/**");
    }

    /** Lets controllers declare an {@link AppUser} parameter for the authenticated caller. */
    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.getParameterType() == AppUser.class;
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mav,
                                          NativeWebRequest request, WebDataBinderFactory binderFactory) {
                return request.getAttribute(AuthInterceptor.USER_ATTR, RequestAttributes.SCOPE_REQUEST);
            }
        });
    }
}
