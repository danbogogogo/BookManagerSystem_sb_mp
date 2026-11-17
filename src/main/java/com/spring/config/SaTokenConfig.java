package com.spring.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpUtil;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 登录拦截配置。
 *
 * 注意：addPathPatterns("/**") 会把「前端静态页面」也一起拦掉，
 * 表现就是浏览器打开首页直接被 401、页面白屏。
 * 所以这里必须把静态资源、接口文档、错误页都排除掉。
 *
 * 以后在 static 下新增文件，记得同步补充到下面的白名单里
 * （或者把前端统一放进 static/web/ 目录，白名单只写 /web/** 就够了）。
 */
@Configuration
public class SaTokenConfig implements WebMvcConfigurer {

    /** 免登录就能访问的路径 */
    private static final String[] EXCLUDE_PATHS = {
            // 登录接口
            "/doLogin",
            // 前端静态页面（放 src/main/resources/static 下）
            "/", "/index.html", "/app.js", "/style.css", "/favicon.ico",
            "/*.js", "/*.css", "/*.html", "/*.map", "/*.ico",
            // Spring 的错误页转发，不排除会和拦截器互相打转
            "/error",
            // 接口文档
            "/doc.html", "/swagger-ui.html", "/swagger-ui/**",
            "/v3/api-docs/**", "/v3/api-docs.yaml", "/webjars/**", "/favicon.svg"
    };

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor(handle -> StpUtil.checkLogin()))
                .addPathPatterns("/**")
                .excludePathPatterns(EXCLUDE_PATHS);
    }
}
