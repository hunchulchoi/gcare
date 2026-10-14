package kr.gcare.config;

import javax.servlet.Filter;
import org.springframework.web.filter.CharacterEncodingFilter;
import org.springframework.web.servlet.support.AbstractAnnotationConfigDispatcherServletInitializer;

public class ApplicationInitializer extends AbstractAnnotationConfigDispatcherServletInitializer {
    @Override protected void customizeRegistration(javax.servlet.ServletRegistration.Dynamic registration) {
        registration.setMultipartConfig(multipartConfig());
    }
    public static javax.servlet.MultipartConfigElement multipartConfig() {
        int cap=kr.gcare.security.SensitiveFieldCipher.MAX_BINARY_BYTES;
        return new javax.servlet.MultipartConfigElement("",cap,cap+1024*1024,cap);
    }
    @Override protected Class<?>[] getRootConfigClasses() {
        return new Class<?>[] {SecurityConfig.class, PersistenceConfig.class};
    }

    @Override protected Class<?>[] getServletConfigClasses() {
        return new Class<?>[] {WebConfig.class};
    }

    @Override protected String[] getServletMappings() {
        return new String[] {"/"};
    }

    @Override protected Filter[] getServletFilters() {
        return new Filter[] {new CharacterEncodingFilter("UTF-8", true)};
    }
}
